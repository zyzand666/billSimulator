package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.XmlDeclarations;
import com.finance.billsim.web.Mem006UplinkRequest;
import com.finance.billsim.web.Mem007UplinkRequest;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * 业务主体上行报文（`MEM.006.001`、`MEM.007.001`）页面模拟发起服务。
 *
 * <p><b>职责契约：</b>本服务按票交所 V1.4 上行 XSD 组装标准 XML 与 191 字节传输头，
 * 全量交由 `InboundMessageService` 走统一协议校验、安全门禁、XSD 校验与业务处理，不绕过任何入站约束。
 */
@Service
public class BusinessSubjectUplinkAdminService {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");
    private static final Pattern NOTE1_PATTERN = Pattern.compile("<Note1>([^<]+)</Note1>");
    private static final Pattern PRC_CD_PATTERN = Pattern.compile("<PrcCd>([^<]+)</PrcCd>");
    private static final Pattern PRC_MSG_PATTERN = Pattern.compile("<PrcMsg>([^<]*)</PrcMsg>");

    private final InboundMessageService inboundMessageService;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final SimulatorProperties properties;
    private final BusinessSubjectMapper subjectMapper;
    private final MessageMapper messageMapper;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造 `BusinessSubjectUplinkAdminService` 并注入入站与主数据协作者。
     */
    public BusinessSubjectUplinkAdminService(
        InboundMessageService inboundMessageService,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        SimulatorProperties properties,
        BusinessSubjectMapper subjectMapper,
        MessageMapper messageMapper,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this.inboundMessageService = inboundMessageService;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.properties = properties;
        this.subjectMapper = subjectMapper;
        this.messageMapper = messageMapper;
        this.businessDateProvider = businessDateProvider;
        this.clock = clock;
    }

    /**
     * 组装并上送 `MEM.006.001` 机构参与者信息维护申请报文。
     */
    public Map<String, Object> submitMem006(Mem006UplinkRequest request) {
        if (request == null) {
            throw new BusinessValidationException("REQUEST_EMPTY", "机构维护申请请求体不能为空");
        }
        String channelCode = requirePattern(
            request.getChannelCode(),
            "^[0-9]{6}$",
            "CHANNEL_CODE_INVALID",
            "业务办理渠道代码必须为 6 位数字"
        );
        String participantCode = requirePattern(
            request.getParticipantCode(),
            "^[0-9]{9}$",
            "PARTICIPANT_CODE_INVALID",
            "维护机构参与者代码必须为 9 位数字"
        );
        String corpRep = trimToNull(request.getLegalRepresentative());
        String regCap = normalizeRegCap(request.getRegisteredCapital());
        String addr = trimToNull(request.getAddress());
        String attn = trimToNull(request.getContactName());
        String tel = trimToNull(request.getContactPhone());
        String fxCd = trimToNull(request.getFax());
        String zpCd = trimToNull(request.getPostCode());
        String note = trimToNull(request.getNote());
        String email = trimToNull(request.getEmail());
        String leiCode = trimToNull(request.getLeiCode());
        if (corpRep == null && regCap == null && addr == null && attn == null
            && tel == null && fxCd == null && zpCd == null && note == null
            && email == null && leiCode == null) {
            throw new BusinessValidationException(
                "BRANCH_CHANGES_EMPTY",
                "请至少填写一项需要变更的机构信息字段"
            );
        }
        String messageId = messageIdService.nextChannelMessageId(channelCode, participantCode);
        LocalDateTime now = LocalDateTime.now(clock);
        StringBuilder xml = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION)
            .append("<Document><MainBody>")
            .append("<MsgId><Id>").append(messageId).append("</Id><CreDtTm>")
            .append(DATE_TIME.format(now)).append("</CreDtTm></MsgId>")
            .append("<Brinfo><MbrId>").append(channelCode).append("</MbrId><MainBrId>")
            .append(participantCode).append("</MainBrId></Brinfo>")
            .append("<InfElmt>")
            .append(optionalElement("CorpRep", corpRep));
        if (regCap != null) {
            xml.append("<RegCap Ccy=\"CNY\">").append(regCap).append("</RegCap>");
        }
        xml.append(optionalElement("Addr", addr))
            .append(optionalElement("Attn", attn))
            .append(optionalElement("Tel", tel))
            .append(optionalElement("FxCd", fxCd))
            .append(optionalElement("ZpCd", zpCd))
            .append(optionalElement("Note", note))
            .append(optionalElement("Email", email))
            .append("</InfElmt>");
        if (leiCode != null) {
            xml.append("<ExtInfs><ExtInf><Name>LEIcode</Name><Value>")
                .append(escape(leiCode))
                .append("</Value></ExtInf></ExtInfs>");
        }
        xml.append("</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>");
        return dispatchUplink("MEM.006.001", channelCode, messageId, xml.toString());
    }

    /**
     * 组装并上送 `MEM.007.001` 企业参与者信息维护申请报文。
     */
    public Map<String, Object> submitMem007(Mem007UplinkRequest request) {
        if (request == null) {
            throw new BusinessValidationException("REQUEST_EMPTY", "企业维护申请请求体不能为空");
        }
        String channelCode = requirePattern(
            request.getChannelCode(),
            "^[0-9]{6}$",
            "CHANNEL_CODE_INVALID",
            "登记申请业务办理渠道代码必须为 6 位数字"
        );
        String changeCategory = trimToNull(request.getChangeCategory());
        if (!"CC00".equals(changeCategory)
            && !"CC01".equals(changeCategory)
            && !"CC02".equals(changeCategory)) {
            throw new BusinessValidationException(
                "CUSTOMER_CHANGE_TYPE_INVALID",
                "企业维护类型必须为 CC00（新增）、CC01（维护）或 CC02（注销）"
            );
        }
        String socCode = requirePattern(
            request.getSocCode(),
            "^[A-Za-z0-9-]{18}$",
            "SOC_CODE_INVALID",
            "统一社会信用代码必须为 18 位字母、数字或短横线"
        );
        LocalDate applyDate = parseApplyDate(request.getApplyDate());
        String subChange = "CC01".equals(changeCategory)
            ? trimToNull(request.getSubChangeCategory())
            : null;
        String subOper = "CC01".equals(changeCategory)
            ? trimToNull(request.getSubOperType())
            : null;
        if ("CC01".equals(changeCategory)) {
            if (subChange == null) {
                throw new BusinessValidationException(
                    "SUB_CHANGE_CATEGORY_REQUIRED",
                    "CC01 企业维护登记必须选择维护子类（SC01–SC06）"
                );
            }
            if (!"OT02".equals(subOper) && !"OT03".equals(subOper)) {
                throw new BusinessValidationException(
                    "SUB_OPER_TYPE_INVALID",
                    "CC01 子类操作类型必须为 OT02（修改）或 OT03（删除）"
                );
            }
        }
        boolean isAdd = "CC00".equals(changeCategory);
        boolean isModify = "CC01".equals(changeCategory) && "OT02".equals(subOper);
        String participantSegment = resolveParticipantSegment(channelCode);
        String messageId = messageIdService.nextChannelMessageId(channelCode, participantSegment);
        LocalDateTime now = LocalDateTime.now(clock);

        StringBuilder xml = new StringBuilder(XmlDeclarations.UTF8_XML_DECLARATION)
            .append("<Document><MainBody>")
            .append("<MsgId><Id>").append(messageId).append("</Id><CreDtTm>")
            .append(DATE_TIME.format(now)).append("</CreDtTm></MsgId>")
            .append("<RgstInf><AppBrId>").append(channelCode).append("</AppBrId></RgstInf>")
            .append("<BusiInf>")
            .append("<Dt>").append(DATE.format(applyDate)).append("</Dt>")
            .append("<ChgCtgy>").append(changeCategory).append("</ChgCtgy>")
            .append(optionalElement("SubChgCtgy", subChange))
            .append(optionalElement("SCOperTp", subOper))
            .append(optionalElement("Note", trimToNull(request.getNote())))
            .append("</BusiInf>");

        // CorpAttr 始终必输；仅 CC00 或 CC01+SC01+OT02 下发非 SocCode 详情字段。
        xml.append("<CorpAttr>");
        boolean includeFullCorpAttr = isAdd || (isModify && "SC01".equals(subChange));
        if (includeFullCorpAttr) {
            xml.append(optionalElement("Name", trimToNull(request.getCustomerName())))
                .append("<SocCode>").append(escape(socCode)).append("</SocCode>")
                .append(optionalElement("LccCode", trimToNull(request.getLccCode())))
                .append(optionalElement("LeiCode", trimToNull(request.getLeiCode())))
                .append(optionalElement("Email", trimToNull(request.getEmail())))
                .append(optionalElement("ResiAddr", trimToNull(request.getRegisteredAddress())))
                .append(optionalElement("MainBusiAddr", trimToNull(request.getMainBusinessAddress())));
        } else {
            String name = trimToNull(request.getCustomerName());
            if (name != null) {
                xml.append(optionalElement("Name", name));
            }
            xml.append("<SocCode>").append(escape(socCode)).append("</SocCode>");
        }
        xml.append("</CorpAttr>");

        // CorpProp（SC02）
        if (isAdd || (isModify && "SC02".equals(subChange))) {
            String propXml = optionalElement("CorpScale", trimToNull(request.getCorpScale()))
                + optionalElement("IndCls", trimToNull(request.getIndustryCode()))
                + optionalElement("DrAcg", trimToNull(request.getAgricultureFlag()))
                + optionalElement("IsGr", trimToNull(request.getGreenFlag()))
                + optionalElement("CorpTp", trimToNull(request.getCorpType()))
                + optionalElement("IsTech", trimToNull(request.getTechFlag()));
            if (!propXml.isEmpty()) {
                xml.append("<CorpProp>").append(propXml).append("</CorpProp>");
            }
        }

        // CorpCdtRatgsInf（SC03）
        if (isAdd || (isModify && "SC03".equals(subChange))) {
            String rating = trimToNull(request.getCreditRating());
            String subject = trimToNull(request.getRatingSubject());
            String dueDate = trimToNull(request.getRatingDueDate());
            if (rating != null || subject != null || dueDate != null) {
                if (rating == null || subject == null || dueDate == null) {
                    throw new BusinessValidationException(
                        "CREDIT_RATING_INCOMPLETE",
                        "企业信用评级、评级机构与评级到期日必须同时填写"
                    );
                }
                xml.append("<CorpCdtRatgsInf>")
                    .append("<CdtRatgs>").append(escape(rating)).append("</CdtRatgs>")
                    .append("<RatgSub>").append(escape(subject)).append("</RatgSub>")
                    .append("<RatgDueDt>").append(escape(dueDate)).append("</RatgDueDt>")
                    .append("</CorpCdtRatgsInf>");
            }
        }

        // CorpAcctInf（SC04）
        if (isAdd || (isModify && "SC04".equals(subChange))) {
            List<Mem007UplinkRequest.AccountItem> accounts = request.getAccounts();
            if (accounts != null) {
                for (Mem007UplinkRequest.AccountItem item : accounts) {
                    if (item == null) {
                        continue;
                    }
                    String oper = trimToNull(item.getAcctOperTp());
                    if (oper == null) {
                        oper = isAdd ? "OT01" : "OT02";
                    }
                    String acctNm = trimToNull(item.getAcctName());
                    String acct = trimToNull(item.getAcctNo());
                    String svcr = trimToNull(item.getAcctSvcr());
                    if (acctNm == null && acct == null && svcr == null) {
                        continue;
                    }
                    xml.append("<CorpAcctInf>")
                        .append("<AcctOperTp>").append(escape(oper)).append("</AcctOperTp>")
                        .append("<AcctNm>").append(escape(acctNm == null ? "" : acctNm)).append("</AcctNm>")
                        .append("<Acct>").append(escape(acct == null ? "" : acct)).append("</Acct>")
                        .append("<AcctSvcr>").append(escape(svcr == null ? "" : svcr)).append("</AcctSvcr>")
                        .append(optionalElement("AcctType", trimToNull(item.getAcctType())))
                        .append(optionalElement("AcctFctvDt", trimToNull(item.getAcctFctvDt())))
                        .append(optionalElement("AcctDueDt", trimToNull(item.getAcctDueDt())));
                    String agentXml = optionalElement("Name", trimToNull(item.getAgentName()))
                        + optionalElement("Phone", trimToNull(item.getAgentPhone()))
                        + optionalElement("DocTp", trimToNull(item.getAgentDocType()))
                        + optionalElement("CertiNum", trimToNull(item.getAgentCertiNum()));
                    if (!agentXml.isEmpty()) {
                        xml.append("<AcctAgentInf>").append(agentXml).append("</AcctAgentInf>");
                    }
                    xml.append(optionalElement("AutoClsFlag", trimToNull(item.getAutoClsFlag())))
                        .append("</CorpAcctInf>");
                }
            }
        }

        // PsnInf（SC05）
        if (isAdd || (isModify && "SC05".equals(subChange))) {
            String psnXml = optionalElement("Name", trimToNull(request.getLegalRepName()))
                + optionalElement("DocTp", trimToNull(request.getLegalRepDocType()))
                + optionalElement("DocNb", trimToNull(request.getLegalRepDocNo()));
            if (!psnXml.isEmpty()) {
                xml.append("<PsnInf>").append(psnXml).append("</PsnInf>");
            }
        }

        // AttInfCol（SC06）
        if (isAdd || (isModify && "SC06".equals(subChange))) {
            List<Mem007UplinkRequest.AttachmentItem> attachments = request.getAttachments();
            if (attachments != null && !attachments.isEmpty()) {
                StringBuilder attXml = new StringBuilder();
                for (Mem007UplinkRequest.AttachmentItem att : attachments) {
                    if (att == null) {
                        continue;
                    }
                    String attType = trimToNull(att.getAttType());
                    String attBtNo = trimToNull(att.getAttBtNo());
                    if (attType == null && attBtNo == null) {
                        continue;
                    }
                    attXml.append("<AttInf>")
                        .append("<AttType>").append(escape(attType == null ? "" : attType)).append("</AttType>")
                        .append("<AttBtNo>").append(escape(attBtNo == null ? "" : attBtNo)).append("</AttBtNo>")
                        .append("</AttInf>");
                }
                if (attXml.length() > 0) {
                    xml.append("<AttInfCol>").append(attXml).append("</AttInfCol>");
                }
            }
        }

        xml.append("</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>");
        return dispatchUplink("MEM.007.001", channelCode, messageId, xml.toString());
    }

    private Map<String, Object> dispatchUplink(
        String messageCode,
        String senderChannel,
        String messageId,
        String xml
    ) {
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            messageId,
            senderChannel,
            properties.getExchangeChannelCode(),
            senderChannel,
            properties.getExchangeChannelCode(),
            "U"
        );
        InboundResult inbound = inboundMessageService.handle(
            headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8))
        );
        Map<String, Object> response = new LinkedHashMap<String, Object>();
        response.put("messageCode", messageCode);
        response.put("messageId", messageId);
        response.put("messageInstanceId", inbound.getMessageInstanceId());
        response.put("status", inbound.getStatus());
        response.put("resultMessage", inbound.getResultMessage());
        response.put("traceId", inbound.getTraceId());
        if (inbound.getTraceId() != null) {
            List<MessageRecord> related = messageMapper.findByCorrelationId(inbound.getTraceId());
            for (MessageRecord record : related) {
                if ("CIM.001.002".equals(record.getMessageCode())) {
                    response.put("confirmationMessageInstanceId", record.getId());
                    response.put("confirmationMessageId", record.getMessageId());
                    MessagePayloadRecord payload = messageMapper.findPayload(record.getId());
                    if (payload != null && payload.getRawXml() != null) {
                        String cimXml = payload.getRawXml();
                        response.put("confirmationProcessCode", extractFirst(PRC_CD_PATTERN, cimXml));
                        response.put(
                            "confirmationProcessMessage",
                            unescapeXml(extractFirst(PRC_MSG_PATTERN, cimXml))
                        );
                        String allocatedAccount = extractFirst(NOTE1_PATTERN, cimXml);
                        if (allocatedAccount != null) {
                            response.put("allocatedBillAccountNo", allocatedAccount);
                        }
                    }
                    break;
                }
            }
        }
        return response;
    }

    private String resolveParticipantSegment(String channelCode) {
        for (BranchParticipantRecord branch : subjectMapper.findBranches()) {
            String status = branch.getBranchStatus();
            if (channelCode.equals(branch.getBusinessChannelCode())
                && ("ST01".equals(status) || "ACTIVE".equals(status))
                && branch.getParticipantCode() != null
                && branch.getParticipantCode().matches("^[0-9]{9}$")) {
                return branch.getParticipantCode();
            }
        }
        return "000000000";
    }

    private LocalDate parseApplyDate(String value) {
        String text = trimToNull(value);
        if (text == null) {
            return businessDateProvider.currentDate();
        }
        try {
            return LocalDate.parse(text, DATE);
        } catch (DateTimeParseException exception) {
            throw new BusinessValidationException(
                "APPLY_DATE_INVALID",
                "申请日期格式必须为 yyyy-MM-dd：" + text
            );
        }
    }

    private String normalizeRegCap(String value) {
        String text = trimToNull(value);
        if (text == null) {
            return null;
        }
        try {
            BigDecimal amount = new BigDecimal(text);
            if (amount.signum() < 0) {
                throw new BusinessValidationException("REG_CAP_INVALID", "注册资本不能为负数");
            }
            BigDecimal stripped = amount.stripTrailingZeros();
            return stripped.scale() <= 0
                ? stripped.toPlainString()
                : amount.setScale(2, BigDecimal.ROUND_HALF_UP).toPlainString();
        } catch (NumberFormatException exception) {
            throw new BusinessValidationException("REG_CAP_INVALID", "注册资本格式无效：" + text);
        }
    }

    private String unescapeXml(String value) {
        if (value == null) {
            return null;
        }
        return value
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&amp;", "&");
    }

    private String requirePattern(String value, String regex, String code, String message) {
        String text = trimToNull(value);
        if (text == null || !text.matches(regex)) {
            throw new BusinessValidationException(code, message);
        }
        return text;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String optionalElement(String tag, String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        return "<" + tag + ">" + escape(value) + "</" + tag + ">";
    }

    private String extractFirst(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    private String escape(String value) {
        return value.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;");
    }
}
