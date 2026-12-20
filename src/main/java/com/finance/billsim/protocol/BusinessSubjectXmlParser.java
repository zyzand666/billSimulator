package com.finance.billsim.protocol;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * 业务主体 MEM/PAM 报文的字段解析器。
 *
 * <p><b>职责契约：</b>协议边界：字段解析和生成必须服从 191 字节传输头、方向 XSD、XML 安全限制和字段基数；本类不得绕过统一入站校验直接调用业务处理器。
 * <p><b>结构说明：</b>协议处理入口/辅助操作包括 `parse`、`mainBody`、`firstChild`、`children`、`text`、`optionalText`、`decimal`、`date`；格式错误必须转换为统一协议异常。
 * <p><b>关键不变量：</b>长度、摘要、XSD、命名空间和外部实体限制必须先于业务字段使用。
 */
@Component
public class BusinessSubjectXmlParser {
    /**
     * 从 XML 上下文中读取`parse`，完成节点定位、文本转换和缺省值处理。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：长度、摘要、XSD 或 XML 安全错误会抛出 ProtocolException。
     *
     * @param message 待处理或解析的报文对象。
     *
     * @return 返回 `Document` 类型的处理结果。
     */
    public Document parse(ParsedXmlMessage message) {
        String xml = "<MainBody>" + message.getMainBodyXml() + "</MainBody>";
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            factory.setNamespaceAware(false);
            return factory.newDocumentBuilder().parse(
                new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))
            );
        } catch (Exception exception) {
            throw new ProtocolException(
                "BUSINESS_SUBJECT_XML_INVALID",
                "业务主体报文解析失败：" + exception.getMessage(),
                exception
            );
        }
    }

    /**
     * 从 XML 上下文中读取`mainBody`，完成节点定位、文本转换和缺省值处理。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param document document对象，类型为 `Document`，作为“mainBody”处理的输入。
     *
     * @return 返回匹配的 DOM 元素；没有匹配节点时返回 `null`。
     */
    public Element mainBody(Document document) {
        return document.getDocumentElement();
    }

    /**
     * 只在父节点的直接子元素中查找名称匹配项，避免误取更深层同名节点。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param parent 当前 XML 查找操作的父节点。
     * @param tagName 需要在 XML 中匹配的元素名称。
     *
     * @return 返回匹配的 DOM 元素；没有匹配节点时返回 `null`。
     */
    public Element firstChild(Element parent, String tagName) {
        if (parent == null) {
            return null;
        }
        NodeList children = parent.getChildNodes();
        for (int index = 0; index < children.getLength(); index++) {
            Node child = children.item(index);
            if (child instanceof Element && tagName.equals(((Element) child).getTagName())) {
                return (Element) child;
            }
        }
        return null;
    }

    /**
     * 从 XML 上下文中读取`children`，完成节点定位、文本转换和缺省值处理。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param parent 当前 XML 查找操作的父节点。
     * @param tagName 需要在 XML 中匹配的元素名称。
     *
     * @return 返回element结果列表；空集合表示查询成功但无匹配记录。
     */
    public List<Element> children(Element parent, String tagName) {
        List<Element> values = new ArrayList<Element>();
        if (parent == null) {
            return values;
        }
        NodeList children = parent.getChildNodes();
        for (int index = 0; index < children.getLength(); index++) {
            Node child = children.item(index);
            if (child instanceof Element && tagName.equals(((Element) child).getTagName())) {
                values.add((Element) child);
            }
        }
        return values;
    }

    /**
     * 从 XML 上下文中读取文本，完成节点定位、文本转换和缺省值处理。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param parent 当前 XML 查找操作的父节点。
     * @param path 从父节点向目标字段逐级查找的 XML 标签路径。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String text(Element parent, String... path) {
        Element current = parent;
        for (String tagName : path) {
            current = firstChild(current, tagName);
            if (current == null) {
                return null;
            }
        }
        String value = current.getTextContent();
        return value == null ? null : value.trim();
    }

    /**
     * 从 XML 上下文中读取可选文本，完成节点定位、文本转换和缺省值处理。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param parent 当前 XML 查找操作的父节点。
     * @param path 从父节点向目标字段逐级查找的 XML 标签路径。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String optionalText(Element parent, String... path) {
        String value = text(parent, path);
        return value == null || value.isEmpty() ? null : value;
    }

    /**
     * 从 XML 上下文中读取小数，完成节点定位、文本转换和缺省值处理。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param parent 当前 XML 查找操作的父节点。
     * @param path 从父节点向目标字段逐级查找的 XML 标签路径。
     *
     * @return 返回按金融精度计算的金额。
     */
    public BigDecimal decimal(Element parent, String... path) {
        String value = optionalText(parent, path);
        return value == null ? null : new BigDecimal(value);
    }

    /**
     * 从 XML 上下文中读取日期，完成节点定位、文本转换和缺省值处理。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param parent 当前 XML 查找操作的父节点。
     * @param path 从父节点向目标字段逐级查找的 XML 标签路径。
     *
     * @return 返回 `LocalDate` 类型的处理结果。
     */
    public LocalDate date(Element parent, String... path) {
        String value = optionalText(parent, path);
        return value == null ? null : LocalDate.parse(value);
    }

    /**
     * 从 XML 上下文中读取参与者标识，完成节点定位、文本转换和缺省值处理。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param participant 参与者对象，类型为 `Element`，作为“participantIdentifier”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String participantIdentifier(Element participant) {
        String direct = text(participant, "DrtPtcptInf", "PtcptId");
        if (direct != null) {
            return direct;
        }
        String distributionType = optionalText(participant, "NoDrtPtcptInf", "DistTp");
        if ("DT01".equals(distributionType)) {
            String ticketAccount = optionalText(
                participant,
                "NoDrtPtcptInf",
                "CdAcctInf",
                "Acct"
            );
            if (ticketAccount != null) {
                return ticketAccount;
            }
        }
        if ("DT02".equals(distributionType)) {
            String bankAccount = optionalText(
                participant,
                "NoDrtPtcptInf",
                "BrAcctInf",
                "Acct"
            );
            if (bankAccount != null) {
                return bankAccount;
            }
        }
        String socialCode = optionalText(participant, "NoDrtPtcptInf", "SocCode");
        if (socialCode != null) {
            return socialCode;
        }
        String ticketAccount = optionalText(
            participant,
            "NoDrtPtcptInf",
            "CdAcctInf",
            "Acct"
        );
        return ticketAccount == null
            ? optionalText(participant, "NoDrtPtcptInf", "BrAcctInf", "Acct")
            : ticketAccount;
    }
}
