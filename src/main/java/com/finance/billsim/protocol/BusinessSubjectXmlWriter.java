package com.finance.billsim.protocol;

import com.finance.billsim.domain.ActiveManagementAccountRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BranchTraderRecord;
import com.finance.billsim.domain.CreditQuerySubject;
import com.finance.billsim.domain.EnterpriseAttachmentRecord;
import com.finance.billsim.domain.EnterpriseCustomerRecord;
import com.finance.billsim.domain.EnterpriseSettlementAccountRecord;
import com.finance.billsim.domain.MasterDataNotificationData;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 业务主体下行报文组装器。
 *
 * <p><b>职责契约：</b>协议边界：字段解析和生成必须服从 191 字节传输头、方向 XSD、XML 安全限制和字段基数；本类不得绕过统一入站校验直接调用业务处理器。
 * <p><b>结构说明：</b>协议处理入口/辅助操作包括 `mem009Accounts`、`mem009Basic`、`mem009Failure`、`mem012`、`pam004`；格式错误必须转换为统一协议异常。
 * <p><b>关键不变量：</b>长度、摘要、XSD、命名空间和外部实体限制必须先于业务字段使用。
 */
@Component
public class BusinessSubjectXmlWriter {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    /**
     * 按目标 XSD 结构生成`mem009Accounts`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param originalCreatedAt originalcreatedat业务时间。
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param resultMessage 结果报文字符串值，具体格式由对应协议字段约束。
     * @param enterprise 企业对象，类型为 `EnterpriseCustomerRecord`，作为“mem009Accounts”处理的输入。
     * @param accounts 待处理的acco集合。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String mem009Accounts(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String resultCode,
        String resultMessage,
        EnterpriseCustomerRecord enterprise,
        List<EnterpriseSettlementAccountRecord> accounts
    ) {
        return mem009Accounts(
            messageId,
            createdAt,
            originalMessageId,
            originalCreatedAt,
            resultCode,
            resultMessage,
            enterprise,
            accounts,
            true
        );
    }

    /**
     * 按目标 XSD 结构生成企业账户信息查询应答，并按渠道类型控制备用清算路径标识和可选联系人节点。
     *
     * @param messageId 本次报文标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 原报文标识。
     * @param originalCreatedAt 原报文创建时间。
     * @param resultCode 处理结果代码。
     * @param resultMessage 处理结果说明。
     * @param enterprise 被查询企业记录。
     * @param accounts 有效银行结算账户列表。
     * @param supplyChainChannel 是否为供应链平台渠道；仅供应链平台输出 AutoClsFlag。
     *
     * @return 返回符合 down/MEM.009.001 的 XML。
     */
    public String mem009Accounts(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String resultCode,
        String resultMessage,
        EnterpriseCustomerRecord enterprise,
        List<EnterpriseSettlementAccountRecord> accounts,
        boolean supplyChainChannel
    ) {
        StringBuilder xml = documentStart(messageId, createdAt, originalMessageId, originalCreatedAt);
        xml.append(businessControl(resultCode, resultMessage));
        xml.append("<PrtPtInfs>")
            .append(element("Name", enterprise.getCustomerName()))
            .append(element("SocCode", enterprise.getSocCode()))
            .append("</PrtPtInfs>")
            .append(element("QryType", "CT01"))
            .append("<RspnrInf><CorpAcctInfs>")
            .append(element("Qty", String.valueOf(accounts.size())));
        for (EnterpriseSettlementAccountRecord account : accounts) {
            xml.append("<CorpAcctInf>")
                .append(element("AcctNm", account.getAccountName()))
                .append(element("Acct", account.getAccountNo()))
                .append(element("AcctSvcr", account.getOpenBankId()));
            if (supplyChainChannel) {
                xml.append(element("AutoClsFlag", account.getBackupClearingFlag()));
            }
            xml.append(element("AcctType", account.getAccountType()))
                .append(dateElement("AcctFctvDt", account.getEffectiveFrom()))
                .append(dateElement("AcctDueDt", account.getEffectiveTo()))
                .append(dateElement("RegRcdDt", account.getRegistrationDate()));
            if (hasText(account.getAgentName())
                || hasText(account.getAgentPhone())
                || hasText(account.getAgentDocNo())) {
                xml.append("<AcctAgentInf>")
                    .append(element("AcctAgentName", account.getAgentName()))
                    .append(element("AcctAgentPhone", account.getAgentPhone()))
                    .append(element("AcctAgentCertiNum", account.getAgentDocNo()))
                    .append("</AcctAgentInf>");
            }
            xml.append("</CorpAcctInf>");
        }
        xml.append("</CorpAcctInfs></RspnrInf>");
        return documentEnd(xml);
    }

    /**
     * 按目标 XSD 结构生成`mem009Basic`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param originalCreatedAt originalcreatedat业务时间。
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param resultMessage 结果报文字符串值，具体格式由对应协议字段约束。
     * @param enterprise 企业对象，类型为 `EnterpriseCustomerRecord`，作为“mem009Basic”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String mem009Basic(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String resultCode,
        String resultMessage,
        EnterpriseCustomerRecord enterprise,
        List<EnterpriseAttachmentRecord> attachments
    ) {
        StringBuilder xml = documentStart(messageId, createdAt, originalMessageId, originalCreatedAt);
        xml.append(businessControl(resultCode, resultMessage));
        xml.append("<PrtPtInfs>")
            .append(element("Name", enterprise.getCustomerName()))
            .append(element("SocCode", enterprise.getSocCode()))
            .append("</PrtPtInfs>")
            .append(element("QryType", "CT02"))
            .append("<RspnrInf><CorpBasicInfs><CorpAttr>")
            .append(element("Name", enterprise.getCustomerName()))
            .append(element("SocCode", enterprise.getSocCode()))
            .append(element("LccCode", enterprise.getLccCode()))
            .append(element("LeiCode", enterprise.getLeiCode()))
            .append(element("Email", enterprise.getEmail()))
            .append(element("ResiAddr", enterprise.getRegisteredAddress()))
            .append(element("MainBusiAddr", enterprise.getBusinessAddress()))
            .append("</CorpAttr><CorpProp>")
            .append(element("CorpScale", enterprise.getCustomerScale()))
            .append(element("IndCls", enterprise.getIndustryCode()))
            .append(element("DrAcg", enterprise.getAgricultureFlag()))
            .append(element("IsGr", enterprise.getGreenFlag()))
            .append(element("CorpTp", enterprise.getCustomerType()))
            .append(element("IsTech", enterprise.getTechnologyFlag()))
            .append("</CorpProp>");
        if (enterprise.getCreditRating() != null) {
            xml.append("<CorpCdtRatgsInf>")
                .append(element("CdtRatgs", enterprise.getCreditRating()))
                .append(element("RatgSub", enterprise.getRatingSubject()))
                .append(dateElement("RatgDueDt", enterprise.getRatingDueDate()))
                .append("</CorpCdtRatgsInf>");
        }
        xml.append("<PsnInf>")
            .append(element("Name", enterprise.getLegalRepresentativeName()))
            .append(element("DocTp", enterprise.getLegalRepresentativeDocType()))
            .append(element("DocNb", enterprise.getLegalRepresentativeDocNo()))
            .append("</PsnInf>");
        if (attachments != null && !attachments.isEmpty()) {
            xml.append("<AttInfCol>");
            for (EnterpriseAttachmentRecord attachment : attachments) {
                xml.append("<AttInf>")
                    .append(element("AttType", attachment.getAttType()))
                    .append(element("AttBtNo", attachment.getAttBatchNo()))
                    .append("</AttInf>");
            }
            xml.append("</AttInfCol>");
        }
        xml.append("</CorpBasicInfs></RspnrInf>");
        return documentEnd(xml);
    }

    /**
     * 按目标 XSD 结构生成`mem009Failure`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param originalCreatedAt originalcreatedat业务时间。
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param resultMessage 结果报文字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String mem009Failure(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String resultCode,
        String resultMessage
    ) {
        StringBuilder xml = documentStart(messageId, createdAt, originalMessageId, originalCreatedAt);
        xml.append(businessControl(resultCode, resultMessage));
        return documentEnd(xml);
    }

    /**
     * 按目标 XSD 结构生成`mem012`节点或报文片段。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param originalCreatedAt originalcreatedat业务时间。
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param resultMessage 结果报文字符串值，具体格式由对应协议字段约束。
     * @param queried queried对象，类型为 `EnterpriseCustomerRecord`，作为“mem012”处理的输入。
     * @param snapshot 以业务键组织的snaps映射。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String mem012(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String resultCode,
        String resultMessage,
        EnterpriseCustomerRecord queried,
        Map<String, Object> snapshot
    ) {
        String subjectXml = "<NoDrtPtcptInf>"
            + element("Name", queried.getCustomerName())
            + element("SocCode", queried.getSocCode())
            + "</NoDrtPtcptInf>";
        return mem012Response(
            messageId,
            createdAt,
            originalMessageId,
            originalCreatedAt,
            resultCode,
            resultMessage,
            subjectXml,
            queried,
            snapshot
        );
    }

    /**
     * 为直接机构参与者生成支付信用查询应答。
     *
     * <p>实现要点：银票/财票的承兑人是机构参与者时，响应主体使用 `DrtPtcptInf`，避免把机构错误包装成企业主体。
     *
     * @param messageId 本次报文标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 原报文标识。
     * @param originalCreatedAt 原报文创建时间。
     * @param resultCode 处理结果代码。
     * @param resultMessage 处理结果说明。
     * @param queried 被查询的机构参与者。
     * @param snapshot 支付信用快照。
     *
     * @return 返回符合 MEM.012.001 结构的 XML。
     */
    public String mem012(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String resultCode,
        String resultMessage,
        BranchParticipantRecord queried,
        Map<String, Object> snapshot
    ) {
        String subjectXml = "<DrtPtcptInf>"
            + element("PtcptId", queried.getParticipantCode())
            + "</DrtPtcptInf>";
        return mem012Response(
            messageId,
            createdAt,
            originalMessageId,
            originalCreatedAt,
            resultCode,
            resultMessage,
            subjectXml,
            null,
            snapshot
        );
    }

    /**
     * 按被查询主体列表生成支付信用查询应答。
     *
     * <p>实现要点：每个被查询主体生成一个 `RspnrInf`；企业主体使用 `NoDrtPtcptInf`，
     * 机构主体使用 `DrtPtcptInf/PtcptId`，并分别附加信用评级和 T-1 支付信用金额。
     *
     * @param messageId 本次报文标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 原报文标识。
     * @param originalCreatedAt 原报文创建时间。
     * @param resultCode 处理结果代码。
     * @param resultMessage 处理结果说明。
     * @param subjects 被查询主体列表。
     * @param snapshots 按“渠道|主体识别代码”索引的信用快照。
     *
     * @return 返回符合 MEM.012.001 结构的 XML。
     */
    public String mem012(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String resultCode,
        String resultMessage,
        List<CreditQuerySubject> subjects,
        Map<String, Map<String, Object>> snapshots
    ) {
        StringBuilder xml = documentStart(messageId, createdAt, originalMessageId, originalCreatedAt);
        xml.append(businessControl(resultCode, resultMessage));
        for (CreditQuerySubject subject : subjects) {
            xml.append("<RspnrInf><RspnrInfs>");
            if (subject.getEnterprise() != null) {
                xml.append("<NoDrtPtcptInf>")
                    .append(element("Name", subject.getEnterprise().getCustomerName()))
                    .append(element("SocCode", subject.getEnterprise().getSocCode()))
                    .append("</NoDrtPtcptInf>");
            } else if (subject.getBranch() != null) {
                xml.append("<DrtPtcptInf>")
                    .append(element("PtcptId", subject.getBranch().getParticipantCode()))
                    .append("</DrtPtcptInf>");
            } else {
                throw new IllegalArgumentException("被查询主体不能同时为空");
            }
            xml.append("</RspnrInfs>");
            if (subject.getCreditEnhancements() != null) {
                for (Map<String, Object> enhancement : subject.getCreditEnhancements()) {
                    String category = mapString(enhancement, "business_category");
                    String enhancerBrId = mapString(enhancement, "enhancer_participant_code");
                    BigDecimal creditAmt = mapDecimal(enhancement, "credit_amount");
                    LocalDate enhanceDate = mapLocalDate(enhancement, "created_at");
                    if (enhancerBrId != null
                        && enhancerBrId.matches("[0-9]{9}")
                        && creditAmt != null
                        && enhanceDate != null) {
                        String tp = "BC16".equals(category) ? "01" : "02";
                        xml.append("<CdtGrntInf>")
                            .append(element("Tp", tp))
                            .append(moneyElement("Amt", creditAmt))
                            .append(dateElement("Dt", enhanceDate))
                            .append(element("BrId", enhancerBrId))
                            .append("</CdtGrntInf>");
                    }
                }
            }
            List<EnterpriseCustomerRecord> ratingList = subject.getRatingRecords();
            if (ratingList != null && !ratingList.isEmpty()) {
                for (EnterpriseCustomerRecord rating : ratingList) {
                    if (rating != null && rating.getCreditRating() != null) {
                        xml.append("<CorpCdtRatgsInf>")
                            .append(element("CdtRatgs", rating.getCreditRating()))
                            .append(element("RatgSub", rating.getRatingSubject()))
                            .append(dateElement("RatgDueDt", rating.getRatingDueDate()))
                            .append(element("RgstAppBrId", rating.getBusinessChannelCode()))
                            .append("</CorpCdtRatgsInf>");
                    }
                }
            } else {
                EnterpriseCustomerRecord rating = subject.getEnterprise();
                if (rating != null && rating.getCreditRating() != null) {
                    xml.append("<CorpCdtRatgsInf>")
                        .append(element("CdtRatgs", rating.getCreditRating()))
                        .append(element("RatgSub", rating.getRatingSubject()))
                        .append(dateElement("RatgDueDt", rating.getRatingDueDate()))
                        .append(element("RgstAppBrId", rating.getBusinessChannelCode()))
                        .append("</CorpCdtRatgsInf>");
                }
            }
            Map<String, Object> snapshot = snapshots.get(subjectKey(subject));
            xml.append("<CdtQryRspn>")
                .append(moneyElement("AccptdAmtSncThsYr", value(snapshot, "acceptedAmountThisYear")))
                .append(moneyElement(
                    "AccptdAmtAmtSncLastYr",
                    value(snapshot, "acceptedAmountSinceLastYear")
                ))
                .append(moneyElement(
                    "AccptdAmtAmtSncLast5Yr",
                    value(snapshot, "acceptedAmountLastFiveYears")
                ))
                .append(moneyElement("AccptdAmt", value(snapshot, "acceptanceBalance")))
                .append(moneyElement("DshnrAmtSncThsYr", BigDecimal.ZERO))
                .append(moneyElement("DshnrAmtSncLastYr", BigDecimal.ZERO))
                .append(moneyElement("DshnrAmtSncLast5Yr", BigDecimal.ZERO))
                .append(moneyElement("DshnrBal", BigDecimal.ZERO))
                .append("</CdtQryRspn></RspnrInf>");
        }
        return documentEnd(xml);
    }

    /**
     * 生成被查询主体的信用快照索引键。
     *
     * @param subject 被查询主体。
     *
     * @return 返回“渠道|主体识别代码”。
     */
    public String subjectKey(CreditQuerySubject subject) {
        return subject.getChannelCode() + "|" + subject.getParticipantIdentifier();
    }

    /**
     * 组装机构或企业主体共同的支付信用查询应答字段。
     *
     * <p>实现要点：复用统一报文头和业务控制节点，把调用方已生成的主体 XML 放入
     * `RspnrInf`，再按可选企业评级补充信用评级和支付信用快照。
     *
     * @param messageId 本次报文标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 原报文标识。
     * @param originalCreatedAt 原报文创建时间。
     * @param resultCode 处理结果代码。
     * @param resultMessage 处理结果说明。
     * @param subjectXml 已组装的企业或直接机构参与者主体节点。
     * @param ratingSubject 可选的信用评级来源；机构响应传入空值。
     * @param snapshot 支付信用快照。
     *
     * @return 返回完整的 MEM.012.001 XML。
     */
    private String mem012Response(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt,
        String resultCode,
        String resultMessage,
        String subjectXml,
        EnterpriseCustomerRecord ratingSubject,
        Map<String, Object> snapshot
    ) {
        StringBuilder xml = documentStart(messageId, createdAt, originalMessageId, originalCreatedAt);
        xml.append(businessControl(resultCode, resultMessage));
        xml.append("<RspnrInf><RspnrInfs>")
            .append(subjectXml)
            .append("</RspnrInfs>");
        if (ratingSubject != null && ratingSubject.getCreditRating() != null) {
            xml.append("<CorpCdtRatgsInf>")
                .append(element("CdtRatgs", ratingSubject.getCreditRating()))
                .append(element("RatgSub", ratingSubject.getRatingSubject()))
                .append(dateElement("RatgDueDt", ratingSubject.getRatingDueDate()))
                .append(element("RgstAppBrId", ratingSubject.getBusinessChannelCode()))
                .append("</CorpCdtRatgsInf>");
        }
        xml.append("<CdtQryRspn>")
            .append(moneyElement("AccptdAmtSncThsYr", value(snapshot, "acceptedAmountThisYear")))
            .append(moneyElement(
                "AccptdAmtAmtSncLastYr",
                value(snapshot, "acceptedAmountSinceLastYear")
            ))
            .append(moneyElement(
                "AccptdAmtAmtSncLast5Yr",
                value(snapshot, "acceptedAmountLastFiveYears")
            ))
            .append(moneyElement("AccptdAmt", value(snapshot, "acceptanceBalance")))
            .append(moneyElement("DshnrAmtSncThsYr", BigDecimal.ZERO))
            .append(moneyElement("DshnrAmtSncLastYr", BigDecimal.ZERO))
            .append(moneyElement("DshnrAmtSncLast5Yr", BigDecimal.ZERO))
            .append(moneyElement("DshnrBal", BigDecimal.ZERO))
            .append("</CdtQryRspn></RspnrInf>");
        return documentEnd(xml);
    }

    /**
     * 按目标 XSD 结构生成`pam004`节点或报文片段。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param enterprise 企业对象，类型为 `EnterpriseCustomerRecord`，作为“pam004”处理的输入。
     * @param accounts 待处理的acco集合。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String pam004(
        String messageId,
        LocalDateTime createdAt,
        EnterpriseCustomerRecord enterprise,
        List<ActiveManagementAccountRecord> accounts
    ) {
        StringBuilder xml = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        xml.append("<CorpAttr>")
            .append(element("Name", enterprise.getCustomerName()))
            .append(element("SocCode", enterprise.getSocCode()))
            .append("</CorpAttr><AcmtAcctInfo>");
        for (ActiveManagementAccountRecord account : accounts) {
            xml.append("<AcctInf>")
                .append(element("AcmtAcctTp", account.getManagementAccountType()))
                .append(element("AcctNm", account.getAccountName()))
                .append(element("Acct", account.getAccountNo()))
                .append(element("OpenBrId", account.getOpenBankId()))
                .append(element("DistTp", account.getDistributionType()))
                .append(element("AcctGrantInfs", account.getGrantPermissions()))
                .append(element("AcctSts", account.getAccountStatus()))
                .append(dateElement("PrpserDate", account.getReportingDate()))
                .append(element("PrpserUser", account.getReportingUser()))
                .append(element("PrpserBrId", account.getReportingBranchId()))
                .append("</AcctInf>");
        }
        xml.append("</AcmtAcctInfo></MainBody><CdesSgntr>SIMULATED</CdesSgntr></Document>");
        return xml.toString();
    }

    /**
     * 按 down/MEM.002.002 XSD 生成机构参与者信息通知。
     *
     * <p>报文标识、机构参与者代码、编码、类别、状态等字段取自规范化后的主数据；
     * 通知类型固定为 AT02 修改，变更时间取报文生成时间。
     *
     * @param messageId 本次报文标识。
     * @param createdAt 报文创建时间。
     * @param branch 变更后的机构参与者主数据。
     *
     * @return 返回符合 MEM.002.002 结构的 XML。
     */
    public String mem002(
        String messageId,
        LocalDateTime createdAt,
        BranchParticipantRecord branch
    ) {
        return mem002(messageId, createdAt, createdAt, branch);
    }

    /**
     * 按 down/MEM.002.002 XSD 生成机构参与者信息通知（支持指定变更时间）。
     *
     * @param messageId 本次报文标识。
     * @param createdAt 报文创建时间。
     * @param changeTime 业务变更时间，空值时回退报文创建时间。
     * @param branch 变更后的机构参与者主数据。
     *
     * @return 返回符合 MEM.002.002 结构的 XML。
     */
    public String mem002(
        String messageId,
        LocalDateTime createdAt,
        LocalDateTime changeTime,
        BranchParticipantRecord branch
    ) {
        LocalDateTime effectiveTime = changeTime == null ? createdAt : changeTime;
        StringBuilder xml = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        xml.append("<BrInfElmt>")
            .append(element("AltrnTp", branch.getChangeType() == null ? "AT02" : branch.getChangeType()))
            .append(element("AltrnTm", DATE_TIME.format(effectiveTime)))
            .append(element("MbrId", branch.getBusinessChannelCode()))
            .append(element("BrId", branch.getParticipantCode()))
            .append(element("BrCd", branch.getParticipantBusinessCode()))
            .append(element("BrTp", branch.getBranchType()))
            .append(element("BrClss", branch.getBranchClass()))
            .append(element("FullNmZh", branch.getFullNameZh()))
            .append(element("FullNmEn", branch.getFullNameEn()))
            .append(element("ShrtNmZh", branch.getShortNameZh()))
            .append(element("ShrtNmEn", branch.getShortNameEn()))
            .append(element("SocCode", branch.getSocCode()))
            .append(element("PrCd", branch.getProvinceCode()))
            .append(element("BrCorpClss", branch.getCorporateClass()))
            .append(dateElement("ProdBegDt", branch.getProductBeginDate()))
            .append(dateElement("ProdEndDt", branch.getProductEndDate()))
            .append(element("BrSts", branch.getBranchStatus()))
            .append(element("TxAcctSts", branch.getTransactionAccountStatus()))
            .append(element("RegAcctSts", branch.getCustodyAccountStatus()))
            .append(element("CorpRep", branch.getLegalRepresentative()))
            .append(regCapElement(branch.getRegisteredCapital()))
            .append(element("Addr", branch.getAddress()))
            .append(element("Attn", branch.getContactName()))
            .append(element("Tel", branch.getContactPhone()))
            .append(element("FxCd", branch.getFax()))
            .append(element("ZpCd", branch.getPostCode()))
            .append(element("SysPartyAcctSvcr", branch.getSystemBankCode()))
            .append(element("EcdsAcctSvcr", branch.getEcdsAcctSvcr()))
            .append(element("EcdsAcctId", branch.getEcdsAcctId()))
            .append(element("Note", branch.getNote()))
            .append("</BrInfElmt>");
        appendLeiCodeExtension(xml, branch.getLeiCode());
        return documentEnd(xml);
    }

    /**
     * 按 down/MEM.005.002 XSD 生成创建修改机构参与者通知。
     *
     * <p>该通知定向发送给机构参与者所属业务办理渠道，操作人类型为 OT02 业务办理渠道，
     * 层级取 1；字段集合与 MEM.002.002 基本一致，多出 OprTp 和 BrLv。
     *
     * @param messageId 本次报文标识。
     * @param createdAt 报文创建时间。
     * @param branch 变更后的机构参与者主数据。
     *
     * @return 返回符合 MEM.005.002 结构的 XML。
     */
    public String mem005(
        String messageId,
        LocalDateTime createdAt,
        BranchParticipantRecord branch
    ) {
        return mem005(messageId, createdAt, createdAt, branch);
    }

    /**
     * 按 down/MEM.005.002 XSD 生成创建修改机构参与者通知（支持指定变更时间）。
     *
     * @param messageId 本次报文标识。
     * @param createdAt 报文创建时间。
     * @param changeTime 业务变更时间，空值时回退报文创建时间。
     * @param branch 变更后的机构参与者主数据。
     *
     * @return 返回符合 MEM.005.002 结构的 XML。
     */
    public String mem005(
        String messageId,
        LocalDateTime createdAt,
        LocalDateTime changeTime,
        BranchParticipantRecord branch
    ) {
        LocalDateTime effectiveTime = changeTime == null ? createdAt : changeTime;
        StringBuilder xml = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        xml.append("<BrInfElmt>")
            .append(element("AltrnTp", branch.getChangeType() == null ? "AT02" : branch.getChangeType()))
            .append(element("AltrnTm", DATE_TIME.format(effectiveTime)))
            .append(element("OprTp", branch.getOperatorType() == null ? "OT02" : branch.getOperatorType()))
            .append(element("MbrId", branch.getBusinessChannelCode()))
            .append(element("BrId", branch.getParticipantCode()))
            .append(element("BrCd", branch.getParticipantBusinessCode()))
            .append(element("BrTp", branch.getBranchType()))
            .append(element("BrClss", branch.getBranchClass()))
            .append(element("FullNmZh", branch.getFullNameZh()))
            .append(element("FullNmEn", branch.getFullNameEn()))
            .append(element("ShrtNmZh", branch.getShortNameZh()))
            .append(element("ShrtNmEn", branch.getShortNameEn()))
            .append(element("SocCode", branch.getSocCode()))
            .append(element("PrCd", branch.getProvinceCode()))
            .append(element("BrCorpClss", branch.getCorporateClass()))
            .append(element("BrLv", branch.getBranchLevel() == null ? "1" : branch.getBranchLevel()))
            .append(dateElement("ProdBegDt", branch.getProductBeginDate()))
            .append(dateElement("ProdEndDt", branch.getProductEndDate()))
            .append(element("BrSts", branch.getBranchStatus()))
            .append(element("BrAcctSvcr", branch.getBranchAccountSvcr()))
            .append(element("BrAcctNm", branch.getBranchAccountName()))
            .append(element("BrAcctId", branch.getBranchAccountId()))
            .append(element("TxAcctId", branch.getTransactionAccountId()))
            .append(element("TxAcctSts", branch.getTransactionAccountStatus()))
            .append(element("RegAcctId", branch.getCustodyAccountId()))
            .append(element("RegAcctSts", branch.getCustodyAccountStatus()))
            .append(element("FAcctNo", branch.getFundAccountNo()))
            .append(element("NonBkAcctSvcr", branch.getNonBankAcctSvcr()))
            .append(element("NonBkWdAcctNm", branch.getNonBankWithdrawalAcctName()))
            .append(element("NonBkWdAcctId", branch.getNonBankWithdrawalAcctId()))
            .append(element("EcdsAcctSvcr", branch.getEcdsAcctSvcr()))
            .append(element("EcdsAcctId", branch.getEcdsAcctId()))
            .append(element("CorpRep", branch.getLegalRepresentative()))
            .append(regCapElement(branch.getRegisteredCapital()))
            .append(element("Addr", branch.getAddress()))
            .append(element("Attn", branch.getContactName()))
            .append(element("Tel", branch.getContactPhone()))
            .append(element("FxCd", branch.getFax()))
            .append(element("ZpCd", branch.getPostCode()))
            .append(element("Note", branch.getNote()))
            .append(element("BrAdmId1", branch.getAdmin1Id()))
            .append(element("BrAdmNm1", branch.getAdmin1Name()))
            .append(element("BrAdmSts1", branch.getAdmin1Status()))
            .append(element("BrAdmId2", branch.getAdmin2Id()))
            .append(element("BrAdmNm2", branch.getAdmin2Name()))
            .append(element("BrAdmSts2", branch.getAdmin2Status()))
            .append("</BrInfElmt>");
        appendLeiCodeExtension(xml, branch.getLeiCode());
        return documentEnd(xml);
    }

    /**
     * 按 down/MEM.013.001 XSD 生成企业补充信息登记转发通知。
     *
     * <p>实现要点：SS01 成功后票交所把签署结果转发给企业已报备且已参与有限追索服务的渠道；
     * 报文体沿用企业的非直接业务主体信息和票据账户，签名使用仿真占位。
     *
     * @param messageId 本次报文标识。
     * @param createdAt 报文创建时间。
     * @param channelCode 目标业务办理渠道。
     * @param enterprise 企业主数据。
     * @param businessValue SS01/SS02/SS03。
     *
     * @return 返回符合 down/MEM.013.001 结构的 XML。
     */
    public String mem013(
        String messageId,
        LocalDateTime createdAt,
        String channelCode,
        EnterpriseCustomerRecord enterprise,
        String businessValue
    ) {
        return mem013(messageId, createdAt, channelCode, enterprise, null, null, businessValue);
    }

    /**
     * 按 down/MEM.013.001 XSD 生成企业补充信息登记转发通知，支持按渠道类型选择 DT01（票据账户）或 DT02（银行结算账户）。
     *
     * @param messageId 本次报文标识。
     * @param createdAt 报文创建时间。
     * @param channelCode 目标业务办理渠道。
     * @param enterprise 企业主数据。
     * @param settlementAccount 非供应链银行渠道转发时可选携带的有效银行结算账户。
     * @param openBranchId 银行结算账户对应的 9 位开户行机构参与者代码。
     * @param businessValue SS01/SS02/SS03。
     *
     * @return 返回符合 down/MEM.013.001 结构的 XML。
     */
    public String mem013(
        String messageId,
        LocalDateTime createdAt,
        String channelCode,
        EnterpriseCustomerRecord enterprise,
        EnterpriseSettlementAccountRecord settlementAccount,
        String openBranchId,
        String businessValue
    ) {
        boolean useBankAccount = settlementAccount != null
            && openBranchId != null
            && openBranchId.matches("[0-9]{9}")
            && settlementAccount.getAccountNo() != null
            && !settlementAccount.getAccountNo().trim().isEmpty();
        StringBuilder xml = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        xml.append("<PsnInf>")
            .append(element("AppBrId", channelCode))
            .append("<NoDrtPtcptInf>")
            .append(element("Name", enterprise.getCustomerName()))
            .append(element("SocCode", enterprise.getSocCode()));
        if (useBankAccount) {
            String acctName = settlementAccount.getAccountName() == null
                || settlementAccount.getAccountName().trim().isEmpty()
                ? enterprise.getCustomerName()
                : settlementAccount.getAccountName();
            xml.append(element("DistTp", "DT02"))
                .append("<BrAcctInf>")
                .append(element("AcctName", acctName))
                .append(element("Acct", settlementAccount.getAccountNo()))
                .append(element("OpenBrId", openBranchId))
                .append("</BrAcctInf>");
        } else {
            xml.append(element("DistTp", "DT01"))
                .append("<CdAcctInf>")
                .append(element("Acct", enterprise.getSubjectIdentifier()))
                .append("</CdAcctInf>");
        }
        xml.append("</NoDrtPtcptInf></PsnInf>")
            .append("<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>")
            .append("<BusiInf>")
            .append(element("BusiItem", "LMTREC"))
            .append(element("BusiValue", businessValue))
            .append("</BusiInf>");
        return documentEnd(xml);
    }

    /**
     * 按 down/MEM.001.002 XSD 生成业务办理渠道信息通知。
     *
     * <p>实现要点：按 XSD 字段顺序拼接变更类型、变更时间、成员机构、类别、名称、状态和可选清算字段，
     * 空值字段不输出，报文签名使用占位文本。
     *
     * @param messageId 本次报文标识。
     * @param createdAt 报文创建时间。
     * @param data 页面提交并校验后的通知数据。
     *
     * @return 返回符合 MEM.001.002 结构的 XML。
     */
    public String mem001(
        String messageId,
        LocalDateTime createdAt,
        MasterDataNotificationData data
    ) {
        StringBuilder xml = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        xml.append("<MbrInfElmt>")
            .append(element("AltrnTp", data.getChangeType()))
            .append(element("AltrnTm", DATE_TIME.format(data.getChangeTime())))
            .append(element("MbrId", data.getTargetChannelCode()))
            .append(element("MbrTp", data.getChannelType()))
            .append(element("MbrNm", data.getChannelName()))
            .append(element("MbrSts", data.getChannelStatus()))
            .append(element("SocCode", data.getSocCode()))
            .append(element("MbrAcctSvcr", data.getClearingBankCode()))
            .append(element("ClearMode", data.getClearingMode()))
            .append(element("SettleConfirm", data.getSettlementConfirmation()))
            .append("</MbrInfElmt>");
        return documentEnd(xml);
    }

    /**
     * 按 down/MEM.004.002 XSD 生成机构参与者新原关系通知。
     *
     * <p>实现要点：按 XSD 字段顺序拼接变更类型、承接生效日期、原机构和承接机构代码；
     * 生效日期只输出 `yyyy-MM-dd`，报文签名使用占位文本。
     *
     * @param messageId 本次报文标识。
     * @param createdAt 报文创建时间。
     * @param data 页面提交并校验后的通知数据。
     *
     * @return 返回符合 MEM.004.002 结构的 XML。
     */
    public String mem004(
        String messageId,
        LocalDateTime createdAt,
        MasterDataNotificationData data
    ) {
        StringBuilder xml = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        xml.append("<SbstitnInfElmt>")
            .append(element("AltrnTp", data.getChangeType()))
            .append(dateElement("AltrnTm", data.getChangeDate()))
            .append(element("OrgnlBrId", data.getOriginalParticipantCode()))
            .append(element("CurBrId", data.getCurrentParticipantCode()))
            .append("</SbstitnInfElmt>");
        return documentEnd(xml);
    }

    /**
     * 按 down/MEM.003.002 XSD 生成机构参与者交易员信息通知。
     *
     * <p>实现要点：按 XSD 节点顺序输出变更类型、变更时间、渠道、机构号、交易员身份、状态及可选联系信息，
     * 空值可选节点不下发，报文签名使用系统占位。
     *
     * @param messageId 本次报文标识。
     * @param createdAt 报文创建时间。
     * @param changeType 变更类型（AT01 新增 / AT02 修改）。
     * @param changeTime 业务变更时间，空值时回退报文创建时间。
     * @param trader 交易员主数据。
     *
     * @return 返回符合 MEM.003.002 结构的 XML。
     */
    public String mem003(
        String messageId,
        LocalDateTime createdAt,
        String changeType,
        LocalDateTime changeTime,
        BranchTraderRecord trader
    ) {
        LocalDateTime effectiveTime = changeTime == null ? createdAt : changeTime;
        StringBuilder xml = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        xml.append("<TrdrInfElmt>")
            .append(element("AltrnTp", changeType == null ? "AT02" : changeType))
            .append(element("AltrnTm", DATE_TIME.format(effectiveTime)))
            .append(element("MbrId", trader.getBusinessChannelCode()))
            .append(element("BrId", trader.getParticipantCode()))
            .append(element("UsrId", trader.getUserId()))
            .append(element("UsrTp", trader.getUserType()))
            .append(element("UsrRole", trader.getUserRole()))
            .append(element("UsrNm", trader.getUserName()))
            .append(element("UsrSts", trader.getUserStatus()))
            .append(element("Addr", trader.getAddress()))
            .append(element("Tel", trader.getTelephone()))
            .append(element("CelPubMk", trader.getMobilePublicFlag()))
            .append(element("Cel", trader.getMobile()))
            .append(element("Personalized", trader.getPersonalized()))
            .append(element("Email", trader.getEmail()))
            .append(element("Note1", trader.getNote1()))
            .append(element("Note2", trader.getNote2()))
            .append("</TrdrInfElmt>");
        return documentEnd(xml);
    }

    /**
     * 生成可选的注册资本节点；未登记注册资本时不下发该节点。
     *
     * @param value 注册资本，单位亿元。
     *
     * @return 返回 RegCap 节点或空字符串。
     */
    private String regCapElement(BigDecimal value) {
        return value == null ? "" : moneyElement("RegCap", value);
    }

    /**
     * 按目标 XSD 结构生成`documentStart`节点或报文片段。
     *
     * <p>实现要点：按目标 XSD 的节点顺序拼接业务主体、参与者、票据和签名占位字段。
     *
     * @param messageId 本次报文或传输消息的业务标识。
     * @param createdAt 报文创建时间。
     * @param originalMessageId 需要关联或应答的原报文标识。
     * @param originalCreatedAt originalcreatedat业务时间。
     *
     * @return 返回 `StringBuilder` 类型的处理结果。
     */
    private StringBuilder documentStart(
        String messageId,
        LocalDateTime createdAt,
        String originalMessageId,
        LocalDateTime originalCreatedAt
    ) {
        StringBuilder xml = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION + "<Document><MainBody>");
        appendMsgId(xml, messageId, createdAt);
        xml.append("<OrgnlMsgId>")
            .append(element("Id", originalMessageId))
            .append(element("CreDtTm", DATE_TIME.format(originalCreatedAt)))
            .append("</OrgnlMsgId>");
        return xml;
    }

    /**
     * 按目标 XSD 结构生成`documentEnd`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param xml xml对象，类型为 `StringBuilder`，作为“documentEnd”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String documentEnd(StringBuilder xml) {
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
    private void appendMsgId(StringBuilder xml, String messageId, LocalDateTime createdAt) {
        xml.append("<MsgId>")
            .append(element("Id", messageId))
            .append(element("CreDtTm", DATE_TIME.format(createdAt)))
            .append("</MsgId>");
    }

    /**
     * 按目标 XSD 结构生成`businessControl`节点或报文片段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param code 业务或协议结果代码。
     * @param message 待处理或解析的报文对象。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String businessControl(String code, String message) {
        return "<BizCtrlInf>"
            + element("PrcCd", code)
            + element("PrcMsg", message)
            + "</BizCtrlInf>";
    }

    /**
     * 生成 `dateElement` 日期/时间节点，按 CPES 报文要求的格式输出。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String dateElement(String name, LocalDate value) {
        return value == null ? "" : element(name, DATE.format(value));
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
        BigDecimal safe = value == null ? BigDecimal.ZERO : value;
        return "<" + name + " Ccy=\"CNY\">"
            + safe.setScale(2, BigDecimal.ROUND_HALF_UP).toPlainString()
            + "</" + name + ">";
    }

    /**
     * 生成 XML 公共内容 `value`，负责可选值、字符转义和文本规范化。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param key key字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回按金融精度计算的金额。
     */
    private BigDecimal value(Map<String, Object> source, String key) {
        if (source == null) {
            return BigDecimal.ZERO;
        }
        Object value = null;
        String normalizedKey = key.replace("_", "").toLowerCase();
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            if (entry.getKey().replace("_", "").equalsIgnoreCase(normalizedKey)) {
                value = entry.getValue();
                break;
            }
        }
        return value == null ? BigDecimal.ZERO : new BigDecimal(String.valueOf(value));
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
        if (value == null || value.isEmpty()) {
            return "";
        }
        return "<" + name + ">" + escape(value) + "</" + name + ">";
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
    /**
     * 机构参与者存在 LEI 码时按规范在扩展属性区输出 LEIcode。
     *
     * @param xml 正在构建的 XML。
     * @param leiCode 20 位 LEI 码，可为空。
     */
    private void appendLeiCodeExtension(StringBuilder xml, String leiCode) {
        if (!hasText(leiCode)) {
            return;
        }
        xml.append("<ExtInfs><ExtInf>")
            .append(element("Name", "LEIcode"))
            .append(element("Value", leiCode.trim()))
            .append("</ExtInf></ExtInfs>");
    }

    /**
     * 判断文本是否包含非空白字符。
     *
     * @param value 待检查文本。
     * @return 非空且非空白时返回 true。
     */
    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private String mapString(Map<String, Object> source, String key) {
        if (source == null) {
            return null;
        }
        String normalizedKey = key.replace("_", "").toLowerCase();
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            if (entry.getKey().replace("_", "").equalsIgnoreCase(normalizedKey)) {
                return entry.getValue() == null ? null : String.valueOf(entry.getValue());
            }
        }
        return null;
    }

    private BigDecimal mapDecimal(Map<String, Object> source, String key) {
        String text = mapString(source, key);
        if (text == null || text.trim().isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(text.trim());
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private LocalDate mapLocalDate(Map<String, Object> source, String key) {
        if (source == null) {
            return null;
        }
        String normalizedKey = key.replace("_", "").toLowerCase();
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            if (entry.getKey().replace("_", "").equalsIgnoreCase(normalizedKey)) {
                Object raw = entry.getValue();
                if (raw == null) {
                    return null;
                }
                if (raw instanceof LocalDate) {
                    return (LocalDate) raw;
                }
                if (raw instanceof LocalDateTime) {
                    return ((LocalDateTime) raw).toLocalDate();
                }
                String text = String.valueOf(raw).trim();
                return text.length() >= 10 ? LocalDate.parse(text.substring(0, 10)) : null;
            }
        }
        return null;
    }

    private String escape(String value) {
        return value.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;");
    }
}
