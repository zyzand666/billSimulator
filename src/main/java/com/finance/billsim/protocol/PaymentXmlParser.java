package com.finance.billsim.protocol;

import com.finance.billsim.service.PaymentInstruction;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/**
 * 付款及清算报文到付款指令的解析器。
 *
 * <p><b>职责契约：</b>协议边界：字段解析和生成必须服从 191 字节传输头、方向 XSD、XML 安全限制和字段基数；本类不得绕过统一入站校验直接调用业务处理器。
 * <p><b>结构说明：</b>协议处理入口/辅助操作包括 `PaymentXmlParser`、`parse`；格式错误必须转换为统一协议异常。
 * <p><b>关键不变量：</b>长度、摘要、XSD、命名空间和外部实体限制必须先于业务字段使用。
 */
@Component
public class PaymentXmlParser {
    private final BusinessSubjectXmlParser parser;

    /**
     * 构造 `PaymentXmlParser` 并保存运行期协作者。注入内容包括：parser对象，类型为 `BusinessSubjectXmlParser`，作为“PaymentXmlParser”处理的输入
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param parser parser对象，类型为 `BusinessSubjectXmlParser`，作为“PaymentXmlParser”处理的输入。
     */
    public PaymentXmlParser(BusinessSubjectXmlParser parser) {
        this.parser = parser;
    }

    /**
     * 从 XML 上下文中读取`parse`，完成节点定位、文本转换和缺省值处理。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param message 待处理或解析的报文对象。
     *
     * @return 返回 `PaymentInstruction` 类型的处理结果。
     */
    public PaymentInstruction parse(ParsedXmlMessage message) {
        Document document = parser.parse(message);
        Element main = parser.mainBody(document);
        PaymentInstruction result = new PaymentInstruction();
        Element applicant = parser.firstChild(main, "PstPsnInf");
        if (applicant != null) {
            result.setApplicantChannelCode(parser.text(applicant, "AppBrId"));
            result.setApplicantIdentifier(parser.participantIdentifier(applicant));
            result.setApplicantSocCode(parser.optionalText(applicant, "NoDrtPtcptInf", "SocCode"));
        }
        Element payer = parser.firstChild(main, "PayInf");
        if (payer != null) {
            result.setPayerChannelCode(parser.text(payer, "AppBrId"));
            result.setPayerIdentifier(parser.participantIdentifier(payer));
            result.setPayerSocCode(parser.optionalText(payer, "NoDrtPtcptInf", "SocCode"));
        }
        Element receiver = parser.firstChild(main, "RcvInf");
        if (receiver != null) {
            result.setReceiverChannelCode(parser.text(receiver, "AppBrId"));
            result.setReceiverIdentifier(parser.participantIdentifier(receiver));
            result.setReceiverSocCode(parser.optionalText(receiver, "NoDrtPtcptInf", "SocCode"));
        }
        Element business = parser.firstChild(main, "BusiInf");
        if (business != null) {
            result.setBusinessDate(parser.date(business, "Dt"));
            result.setBusinessCategory(parser.optionalText(business, "BusiCategory"));
            result.setNote(parser.optionalText(business, "Note"));
        }
        Element settlement = parser.firstChild(main, "SettleInf");
        if (settlement != null) {
            result.setSettlementMode(parser.optionalText(settlement, "SetMode"));
            result.setClearingType(parser.optionalText(settlement, "ClrTp"));
            result.setSettlementDate(parser.date(settlement, "SetDate"));
            result.setSettlementAmount(parser.decimal(settlement, "SetAmt"));
            Element account = parser.firstChild(settlement, "AcctInf");
            if (account != null) {
                result.setAccountName(parser.optionalText(account, "AcctName"));
                result.setAccountNo(parser.optionalText(account, "AcctNo"));
                result.setOpenBranchId(parser.optionalText(account, "BrId"));
            }
        }
        result.setPackageNo(message.getPackageNo());
        result.setSubrange(message.getSubrange());
        result.setPackageAmount(message.getPackageAmount());
        result.setStandardAmount(message.getStandardAmount());
        return result;
    }
}
