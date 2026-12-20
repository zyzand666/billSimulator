package com.finance.billsim.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.ActiveManagementAccountRecord;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BranchTraderRecord;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.BusinessEntityEventRecord;
import com.finance.billsim.domain.CreditQuerySubject;
import com.finance.billsim.domain.EnterpriseAttachmentRecord;
import com.finance.billsim.domain.EnterpriseCustomerRecord;
import com.finance.billsim.domain.EnterpriseSettlementAccountRecord;
import com.finance.billsim.domain.EnterpriseSupplementRecord;
import com.finance.billsim.domain.EnterpriseTicketAccountRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.BusinessSubjectXmlParser;
import com.finance.billsim.protocol.BusinessSubjectXmlWriter;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.ParticipantReference;
import com.finance.billsim.protocol.ProtocolException;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.XsdValidationService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/**
 * MEM/PAM 业务主体报文处理和主数据变更。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `NOTIFICATION_CODES`、`HANDLED_CODES`、`subjectMapper`、`businessMapper`、`messageMapper`、`parser`、`xmlWriter`、`commonWriter`；主要入口包括 `BusinessSubjectMessageService`、`supports`、`handle`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class BusinessSubjectMessageService implements MessageHandler {
    private static final Set<String> NOTIFICATION_CODES = new LinkedHashSet<String>(
        Arrays.asList("MEM.001.002", "MEM.002.002", "MEM.003.002", "MEM.004.002", "MEM.005.002")
    );
    private static final Set<String> HANDLED_CODES = new LinkedHashSet<String>(
        Arrays.asList(
            "MEM.001.002", "MEM.002.002", "MEM.003.002", "MEM.004.002",
            "MEM.005.002", "MEM.006.001", "MEM.007.001", "MEM.008.001",
            "MEM.011.001", "MEM.013.001", "PAM.001.001", "PAM.002.001",
            "PAM.003.001"
        )
    );

    private final BusinessSubjectMapper subjectMapper;
    private final BusinessMapper businessMapper;
    private final MessageMapper messageMapper;
    private final BusinessSubjectXmlParser parser;
    private final BusinessSubjectXmlWriter xmlWriter;
    private final SimulatorXmlWriter commonWriter;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final OutboxService outboxService;
    private final BusinessEntityEligibilityService eligibilityService;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final BusinessDateService businessDateService;
    private final XsdValidationService xsdValidationService;
    private final Clock clock;
    private final ObjectMapper objectMapper;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private DownlinkEndpointPolicy endpointPolicy;

    /**
     * 构造 `BusinessSubjectMessageService` 并保存运行期协作者。注入内容包括：主体持久化接口，用于读取或写入相关表、业务持久化接口，用于读取或写入相关表、报文持久化接口，用于读取或写入相关表、parser对象，类型为 `BusinessSubjectXmlParser`，作为“BusinessSubjectMessageService”处理的输入、XML 报文体生成组件，按 XSD 顺序构造字段、XML 报文体生成组件，按 XSD 顺序构造字段、留痕组件，用于保存报文、状态或协议失败现场、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、待发送箱业务组件，用于完成对应的校验、编排或持久化、准入业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“BusinessSubjectMessageService”处理的输入、统一业务时钟，测试可注入固定时间、object持久化接口，用于读取或写入相关表
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param subjectMapper 主体持久化接口，用于读取或写入相关表。
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param parser parser对象，类型为 `BusinessSubjectXmlParser`，作为“BusinessSubjectMessageService”处理的输入。
     * @param xmlWriter XML 报文体生成组件，按 XSD 顺序构造字段。
     * @param commonWriter XML 报文体生成组件，按 XSD 顺序构造字段。
     * @param messageRecorder 留痕组件，用于保存报文、状态或协议失败现场。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param outboxService 待发送箱业务组件，用于完成对应的校验、编排或持久化。
     * @param eligibilityService 准入业务组件，用于完成对应的校验、编排或持久化。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“BusinessSubjectMessageService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟，测试可注入固定时间。
     * @param objectMapper object持久化接口，用于读取或写入相关表。
     */
    public BusinessSubjectMessageService(
        BusinessSubjectMapper subjectMapper,
        BusinessMapper businessMapper,
        MessageMapper messageMapper,
        BusinessSubjectXmlParser parser,
        BusinessSubjectXmlWriter xmlWriter,
        SimulatorXmlWriter commonWriter,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        OutboxService outboxService,
        BusinessEntityEligibilityService eligibilityService,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        BusinessDateService businessDateService,
        XsdValidationService xsdValidationService,
        Clock clock,
        ObjectMapper objectMapper
    ) {
        this.subjectMapper = subjectMapper;
        this.businessMapper = businessMapper;
        this.messageMapper = messageMapper;
        this.parser = parser;
        this.xmlWriter = xmlWriter;
        this.commonWriter = commonWriter;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.outboxService = outboxService;
        this.eligibilityService = eligibilityService;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
        this.businessDateService = businessDateService;
        this.xsdValidationService = xsdValidationService;
        this.clock = clock;
        this.objectMapper = objectMapper;
    }

    /**
     * 判断当前处理器是否负责指定的 CPES 报文编号。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageCode CPES 报文编号。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    @Override
    public boolean supports(String messageCode) {
        return HANDLED_CODES.contains(messageCode);
    }

    /**
     * 把已解析的 MEM001/MEM004 通知应用到本机主数据并追加变更事件。
     *
     * <p>实现要点：供页面发起的真实下行场景复用同一套主数据更新逻辑；只执行主数据写入和事件留痕，
     * 不生成确认、不改变报文处理状态，也不重复创建业务应答。
     *
     * @param source 已持久化的通知报文实例。
     * @param request 已解析的通知报文。
     * @param messageCode 通知报文编号。
     */
    public void applyNotification(
        MessageRecord source,
        ParsedXmlMessage request,
        String messageCode
    ) {
        if ("MEM.001.002".equals(messageCode)) {
            applyChannelNotification(source, request);
            return;
        }
        if ("MEM.002.002".equals(messageCode) || "MEM.005.002".equals(messageCode)) {
            applyBranchNotification(source, request);
            return;
        }
        if ("MEM.003.002".equals(messageCode)) {
            applyTraderNotification(source, request);
            return;
        }
        if ("MEM.004.002".equals(messageCode)) {
            applyBranchRelationNotification(source, request);
            return;
        }
        throw new BusinessValidationException(
            "BUSINESS_SUBJECT_NOTIFICATION_UNSUPPORTED",
            "不支持应用的主数据通知：" + messageCode
        );
    }

    /**
     * 处理业务主体报文service报文：完成处理器特有的业务校验、状态/关系持久化，并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param originalMessageCode 当前处理的原报文编号。
     *
     * @return 返回处理结果说明。
     */
    @Override
    @Transactional
    public String handle(
        MessageRecord source,
        ParsedXmlMessage request,
        String originalMessageCode
    ) {
        try {
            if ("MEM.006.001".equals(originalMessageCode)
                || "MEM.008.001".equals(originalMessageCode)
                || "MEM.011.001".equals(originalMessageCode)) {
                requireDaytimeProcessing(originalMessageCode);
            }
            if ("MEM.001.002".equals(originalMessageCode)) {
                applyChannelNotification(source, request);
                return completeNotification(source);
            }
            if ("MEM.002.002".equals(originalMessageCode)) {
                applyBranchNotification(source, request);
                return completeNotification(source);
            }
            if ("MEM.003.002".equals(originalMessageCode)) {
                applyTraderNotification(source, request);
                return completeNotification(source);
            }
            if ("MEM.004.002".equals(originalMessageCode)) {
                applyBranchRelationNotification(source, request);
                return completeNotification(source);
            }
            if ("MEM.005.002".equals(originalMessageCode)) {
                applyBranchNotification(source, request);
                return completeNotification(source);
            }
            if ("MEM.006.001".equals(originalMessageCode)) {
                BranchParticipantRecord branch = maintainBranch(source, request);
                return completeBranchMaintenance(source, request, branch);
            }
            if ("MEM.007.001".equals(originalMessageCode)) {
                String note1 = maintainEnterprise(source, request);
                return completeConfirmation(source, request, "企业参与者信息维护成功", note1);
            }
            if ("MEM.008.001".equals(originalMessageCode)) {
                return answerEnterpriseQuery(source, request);
            }
            if ("MEM.011.001".equals(originalMessageCode)) {
                return answerCreditQuery(source, request);
            }
            if ("MEM.013.001".equals(originalMessageCode)) {
                processLimitedRecourse(source, request);
                return completeConfirmation(source, request, "企业补充信息登记处理成功");
            }
            if ("PAM.001.001".equals(originalMessageCode)) {
                processActiveManagement(source, request);
                return completeConfirmation(source, request, "主动管理账户处理成功");
            }
            if ("PAM.002.001".equals(originalMessageCode)) {
                processActiveManagementMaintenance(source, request);
                return completeConfirmation(source, request, "主动管理信息维护成功");
            }
            if ("PAM.003.001".equals(originalMessageCode)) {
                processActiveManagementPermission(source, request);
                return completeConfirmation(source, request, "主动管理权限维护成功");
            }
            throw new BusinessValidationException(
                "BUSINESS_SUBJECT_MESSAGE_UNSUPPORTED",
                "未实现的业务主体报文：" + originalMessageCode
            );
        } catch (BusinessValidationException exception) {
            messageMapper.markProcessed(
                source.getId(),
                "REJECTED",
                exception.getCode(),
                properties.getFailureCode(),
                source.getBusinessCaseId()
            );
            event(
                source,
                request.getMessageId(),
                originalMessageCode,
                "BUSINESS_SUBJECT_MESSAGE",
                originalMessageCode,
                "REJECTED",
                null,
                null,
                properties.getFailureCode(),
                exception.getMessage()
            );
            if (NOTIFICATION_CODES.contains(originalMessageCode)) {
                return "rejected: " + exception.getMessage();
            }
            if ("MEM.008.001".equals(originalMessageCode)) {
                generateQueryFailure(source, request, "MEM.009.001", exception);
                return "rejected: " + exception.getMessage();
            }
            if ("MEM.011.001".equals(originalMessageCode)) {
                generateQueryFailure(source, request, "MEM.012.001", exception);
                return "rejected: " + exception.getMessage();
            }
            generateFailureConfirmation(source, request, exception);
            return "rejected: " + exception.getMessage();
        }
    }

    /**
     * 更新`ChannelNotification`相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     */
    private void applyChannelNotification(MessageRecord source, ParsedXmlMessage request) {
        Document document = parser.parse(request);
        for (Element item : parser.children(parser.mainBody(document), "MbrInfElmt")) {
            String code = required(item, "MbrId", "业务办理渠道代码");
            if ("000000".equals(code) || "999999".equals(code)) {
                throw new BusinessValidationException(
                    "CHANNEL_CODE_RESERVED",
                    "票交所代码 000000 和广播代码 999999 不允许作为业务办理渠道维护"
                );
            }
            BusinessChannelRecord before = subjectMapper.findChannel(code);
            BusinessChannelRecord beforeSnapshot =
                copy(before, BusinessChannelRecord.class);
            BusinessChannelRecord record = before == null
                ? new BusinessChannelRecord()
                : before;
            String channelType = required(item, "MbrTp", "业务办理渠道类别");
            String socCode = text(item, "SocCode");
            String clearingBankCode = text(item, "MbrAcctSvcr");
            String clearingMode = text(item, "ClearMode");
            String settleConfirm = text(item, "SettleConfirm");
            validateChannelConditionalFields(
                channelType,
                socCode,
                clearingBankCode,
                clearingMode,
                settleConfirm
            );
            record.setChannelCode(code);
            record.setChannelType(channelType);
            record.setChannelName(required(item, "MbrNm", "业务办理渠道名称"));
            record.setChannelStatus(normalizeStatus(required(item, "MbrSts", "业务办理渠道状态")));
            record.setSocCode("MT05".equals(channelType) || "MT06".equals(channelType)
                ? socCode
                : null);
            record.setClearingBankCode(clearingBankCode);
            record.setClearingMode(clearingMode);
            record.setSettlementConfirmation(settleConfirm);
            // 渠道生效日属于业务主体日期，取票交所业务日期；更新时保留原生效日。
            // AltrnTm 是报文变更时间（实际时间），不能直接截成业务生效日。
            record.setEffectiveFrom(
                before == null
                    ? businessDateProvider.currentDate()
                    : before.getEffectiveFrom()
            );
            if (before == null) {
                subjectMapper.insertChannel(record);
            } else {
                subjectMapper.updateChannel(record);
            }
            event(source, request.getMessageId(), "MEM.001.002", "CHANNEL", code,
                before == null ? "CREATED" : "UPDATED", beforeSnapshot, record,
                properties.getSuccessCode(), "业务办理渠道通知已应用");
        }
    }

    /**
     * 更新`BranchNotification`相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；读取处理所需的票据、报文、业务案例或交易关系；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     */
    private void applyBranchNotification(MessageRecord source, ParsedXmlMessage request) {
        Document document = parser.parse(request);
        for (Element item : parser.children(parser.mainBody(document), "BrInfElmt")) {
            String channelCode = required(item, "MbrId", "业务办理渠道代码");
            String participantCode = required(item, "BrId", "机构参与者代码");
            if (!"000000".equals(channelCode)) {
                BusinessChannelRecord ownerChannel = subjectMapper.findChannel(channelCode);
                if (ownerChannel == null) {
                    throw new BusinessValidationException(
                        "CHANNEL_NOT_FOUND",
                        "机构参与者所属业务办理渠道未报备：" + channelCode
                    );
                }
                String ownerType = ownerChannel.getChannelType();
                if ("MT05".equals(ownerType)
                    || "MT06".equals(ownerType)
                    || "SUPPLY_CHAIN".equals(ownerType)
                    || "B2B".equals(ownerType)) {
                    throw new BusinessValidationException(
                        "PLATFORM_CHANNEL_BRANCH_FORBIDDEN",
                        "供应链/B2B 平台渠道不允许维护机构参与者：" + channelCode
                    );
                }
            }
            BranchParticipantRecord before = subjectMapper.findBranch(
                channelCode,
                participantCode
            );
            BranchParticipantRecord beforeSnapshot =
                copy(before, BranchParticipantRecord.class);
            BranchParticipantRecord record = before == null
                ? defaultBranch(channelCode, participantCode)
                : before;
            record.setParticipantBusinessCode(text(item, "BrCd"));
            String branchType = text(item, "BrTp");
            String branchClass = text(item, "BrClss");
            if (branchType != null && branchClass != null
                && !branchType.isEmpty() && !branchClass.isEmpty()
                && branchClass.charAt(0) != branchType.charAt(0)) {
                throw new BusinessValidationException(
                    "BRANCH_CLASS_TYPE_MISMATCH",
                    "机构参与者类型代码 " + branchClass + " 与机构类别 " + branchType + " 不匹配"
                );
            }
            record.setBranchType(branchType);
            record.setBranchClass(branchClass);
            record.setFullNameZh(text(item, "FullNmZh"));
            record.setFullNameEn(text(item, "FullNmEn"));
            record.setShortNameZh(text(item, "ShrtNmZh"));
            record.setShortNameEn(text(item, "ShrtNmEn"));
            record.setSocCode(text(item, "SocCode"));
            record.setProvinceCode(text(item, "PrCd"));
            record.setCorporateClass(text(item, "BrCorpClss"));
            LocalDate prodBegDt = optionalDate(text(item, "ProdBegDt"));
            LocalDate prodEndDt = optionalDate(text(item, "ProdEndDt"));
            if (prodBegDt != null && prodEndDt != null && prodEndDt.isBefore(prodBegDt)) {
                throw new BusinessValidationException(
                    "PRODUCT_DATE_INVALID",
                    "产品有效期止不能早于产品有效期起"
                );
            }
            record.setProductBeginDate(prodBegDt);
            record.setProductEndDate(prodEndDt);
            record.setBranchStatus(normalizeBranchStatus(text(item, "BrSts")));
            record.setTransactionAccountStatus(
                normalizeBranchStatus(text(item, "TxAcctSts"))
            );
            record.setCustodyAccountStatus(
                normalizeBranchStatus(text(item, "RegAcctSts"))
            );
            record.setLegalRepresentative(text(item, "CorpRep"));
            record.setRegisteredCapital(decimal(item, "RegCap"));
            record.setAddress(text(item, "Addr"));
            record.setContactName(text(item, "Attn"));
            record.setContactPhone(text(item, "Tel"));
            record.setFax(text(item, "FxCd"));
            record.setPostCode(text(item, "ZpCd"));
            boolean isMem005 = "MEM.005.002".equals(source.getMessageCode());
            String systemBankCode = isMem005
                ? text(item, "BrAcctSvcr")
                : text(item, "SysPartyAcctSvcr");
            if (!isMem005 && systemBankCode == null) {
                systemBankCode = text(item, "BrAcctSvcr");
            }
            if (!isMem005 && systemBankCode == null && before != null) {
                // MEM.002 中 SysPartyAcctSvcr 为可选项，缺省时保留已有机构大额行号避免破坏法人行号校验；
                // MEM.005 显式清空 BrAcctSvcr 时同步清空 systemBankCode，避免与联动 MEM.002 分叉。
                systemBankCode = before.getSystemBankCode();
            }
            record.setSystemBankCode(systemBankCode);
            record.setNote(text(item, "Note"));
            record.setEmail(textOrExisting(
                item,
                "Email",
                before == null ? null : before.getEmail()
            ));
            String leiCode = extensionValue(parser.mainBody(document), "LEIcode");
            if (leiCode == null) {
                leiCode = extensionValue(item, "LEIcode");
            }
            if (leiCode == null) {
                leiCode = text(item, "LeiCode");
            }
            if (leiCode != null && !leiCode.matches("[A-Za-z0-9]{20}")) {
                throw new BusinessValidationException(
                    "LEI_CODE_INVALID",
                    "LEI 码必须为 20 位字母或数字"
                );
            }
            record.setLeiCode(leiCode);
            record.setEcdsAcctSvcr(text(item, "EcdsAcctSvcr"));
            record.setEcdsAcctId(text(item, "EcdsAcctId"));
            record.setBranchAccountSvcr(isMem005
                ? text(item, "BrAcctSvcr")
                : textOrExisting(item, "BrAcctSvcr", before == null ? null : before.getBranchAccountSvcr()));
            record.setBranchAccountName(isMem005
                ? text(item, "BrAcctNm")
                : textOrExisting(item, "BrAcctNm", before == null ? null : before.getBranchAccountName()));
            record.setBranchAccountId(isMem005
                ? text(item, "BrAcctId")
                : textOrExisting(item, "BrAcctId", before == null ? null : before.getBranchAccountId()));
            record.setTransactionAccountId(isMem005
                ? text(item, "TxAcctId")
                : textOrExisting(item, "TxAcctId", before == null ? null : before.getTransactionAccountId()));
            record.setCustodyAccountId(isMem005
                ? text(item, "RegAcctId")
                : textOrExisting(item, "RegAcctId", before == null ? null : before.getCustodyAccountId()));
            record.setFundAccountNo(isMem005
                ? text(item, "FAcctNo")
                : textOrExisting(item, "FAcctNo", before == null ? null : before.getFundAccountNo()));
            record.setNonBankAcctSvcr(isMem005
                ? text(item, "NonBkAcctSvcr")
                : textOrExisting(item, "NonBkAcctSvcr", before == null ? null : before.getNonBankAcctSvcr()));
            record.setNonBankWithdrawalAcctName(isMem005
                ? text(item, "NonBkWdAcctNm")
                : textOrExisting(item, "NonBkWdAcctNm", before == null ? null : before.getNonBankWithdrawalAcctName()));
            record.setNonBankWithdrawalAcctId(isMem005
                ? text(item, "NonBkWdAcctId")
                : textOrExisting(item, "NonBkWdAcctId", before == null ? null : before.getNonBankWithdrawalAcctId()));
            record.setBranchLevel(textOrExisting(
                item,
                "BrLv",
                before == null ? null : before.getBranchLevel()
            ));
            record.setOperatorType(textOrExisting(
                item,
                "OprTp",
                before == null ? null : before.getOperatorType()
            ));
            record.setChangeType(textOrExisting(
                item,
                "AltrnTp",
                before == null ? null : before.getChangeType()
            ));
            record.setAdmin1Id(isMem005
                ? text(item, "BrAdmId1")
                : textOrExisting(item, "BrAdmId1", before == null ? null : before.getAdmin1Id()));
            record.setAdmin1Name(isMem005
                ? text(item, "BrAdmNm1")
                : textOrExisting(item, "BrAdmNm1", before == null ? null : before.getAdmin1Name()));
            record.setAdmin1Status(isMem005
                ? text(item, "BrAdmSts1")
                : textOrExisting(item, "BrAdmSts1", before == null ? null : before.getAdmin1Status()));
            record.setAdmin2Id(isMem005
                ? text(item, "BrAdmId2")
                : textOrExisting(item, "BrAdmId2", before == null ? null : before.getAdmin2Id()));
            record.setAdmin2Name(isMem005
                ? text(item, "BrAdmNm2")
                : textOrExisting(item, "BrAdmNm2", before == null ? null : before.getAdmin2Name()));
            record.setAdmin2Status(isMem005
                ? text(item, "BrAdmSts2")
                : textOrExisting(item, "BrAdmSts2", before == null ? null : before.getAdmin2Status()));
            if (isMem005) {
                validateAdminTriple("1", record.getAdmin1Id(), record.getAdmin1Name(), record.getAdmin1Status());
                validateAdminTriple("2", record.getAdmin2Id(), record.getAdmin2Name(), record.getAdmin2Status());
            }
            validateBranchForStorage(record);
            if (before == null) {
                subjectMapper.insertBranch(record);
            } else {
                subjectMapper.updateBranch(record);
            }
            event(source, request.getMessageId(), source.getMessageCode(), "BRANCH",
                channelCode + ":" + participantCode,
                before == null ? "CREATED" : "UPDATED", beforeSnapshot, record,
                properties.getSuccessCode(), "机构参与者通知已应用");
        }
    }

    /**
     * 更新`TraderNotification`相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     */
    private void applyTraderNotification(MessageRecord source, ParsedXmlMessage request) {
        Document document = parser.parse(request);
        for (Element item : parser.children(parser.mainBody(document), "TrdrInfElmt")) {
            String channelCode = required(item, "MbrId", "业务办理渠道代码");
            String participantCode = required(item, "BrId", "机构参与者代码");
            BranchParticipantRecord branch =
                subjectMapper.findBranch(channelCode, participantCode);
            if (branch == null) {
                throw new BusinessValidationException(
                    "BRANCH_NOT_FOUND",
                    "交易员所属机构参与者未报备：" + participantCode
                );
            }
            if ("ST03".equals(branch.getBranchStatus())) {
                throw new BusinessValidationException(
                    "BRANCH_CANCELED",
                    "已注销机构参与者不允许新增或修改交易员：" + participantCode
                );
            }
            String userId = required(item, "UsrId", "交易员用户 ID");
            BranchTraderRecord before = subjectMapper.findTrader(
                channelCode,
                participantCode,
                userId
            );
            BranchTraderRecord beforeSnapshot =
                copy(before, BranchTraderRecord.class);
            BranchTraderRecord record = before == null
                ? new BranchTraderRecord()
                : before;
            String userRole = text(item, "UsrRole");
            if (userRole != null && !"UR01".equals(userRole)) {
                throw new BusinessValidationException(
                    "TRADER_USER_ROLE_INVALID",
                    "MEM.003.002 仅同步交易员信息，用户身份（UsrRole）必须为 UR01"
                );
            }
            record.setBusinessChannelCode(channelCode);
            record.setParticipantCode(participantCode);
            record.setUserId(userId);
            record.setUserType(text(item, "UsrTp"));
            record.setUserRole(userRole == null ? "UR01" : userRole);
            record.setUserName(required(item, "UsrNm", "交易员姓名"));
            record.setUserStatus(normalizeTraderStatus(required(item, "UsrSts", "交易员状态")));
            record.setAddress(text(item, "Addr"));
            record.setTelephone(text(item, "Tel"));
            record.setMobilePublicFlag(text(item, "CelPubMk"));
            record.setMobile(text(item, "Cel"));
            String traderEmail = text(item, "Email");
            record.setEmail(traderEmail == null ? null : validateEmail(traderEmail));
            record.setPersonalized(text(item, "Personalized"));
            record.setNote1(text(item, "Note1"));
            record.setNote2(text(item, "Note2"));
            if (before == null) {
                subjectMapper.insertTrader(record);
            } else {
                subjectMapper.updateTrader(record);
            }
            event(source, request.getMessageId(), "MEM.003.002", "TRADER",
                channelCode + ":" + participantCode + ":" + userId,
                before == null ? "CREATED" : "UPDATED", beforeSnapshot, record,
                properties.getSuccessCode(), "交易员通知已应用");
        }
    }

    /**
     * 更新`BranchRelationNotification`相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：先校验被承接机构与承接机构的存在性、状态、重复承接和环路约束，再写入或撤销
     * `sim_branch_relation`；承接生效时同步注销原机构（含交易/托管账户）与交易员并写入变更事件；
     * 撤销（CC02）或延后生效日且原机构无其他已生效承接关系时，恢复原机构与交易员状态并留痕。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     */
    private void applyBranchRelationNotification(
        MessageRecord source,
        ParsedXmlMessage request
    ) {
        Document document = parser.parse(request);
        LocalDate currentBusinessDate = businessDateProvider.currentDate();
        for (Element item : parser.children(parser.mainBody(document), "SbstitnInfElmt")) {
            String relationType = required(item, "AltrnTp", "承接关系变更类型");
            String original = required(item, "OrgnlBrId", "被承接机构参与者代码");
            String current = required(item, "CurBrId", "承接机构参与者代码");
            LocalDate effectiveDate = requiredDate(item, "AltrnTm", "承接关系生效日期");
            if (original.equals(current)) {
                throw new BusinessValidationException(
                    "BRANCH_RELATION_SELF_INVALID",
                    "被承接机构与承接机构不能相同"
                );
            }
            if ("CC02".equals(relationType)) {
                Map<String, Object> before = subjectMapper.findActiveBranchRelation(
                    original,
                    current
                );
                if (before == null) {
                    throw new BusinessValidationException(
                        "BRANCH_RELATION_NOT_FOUND",
                        "待撤销的承接关系不存在或已撤销"
                    );
                }
                if (subjectMapper.revokeBranchRelation(original, current, effectiveDate) < 1) {
                    throw new BusinessValidationException(
                        "BRANCH_RELATION_REVOKE_FAILED",
                        "承接关系撤销失败"
                    );
                }
                restoreBranchIfNoEffectiveRelation(
                    source,
                    request.getMessageId(),
                    original,
                    current,
                    currentBusinessDate,
                    "承接关系撤销（" + original + " -> " + current + "），被承接机构恢复正常状态",
                    "承接关系撤销（" + original + " -> " + current + "），被承接机构交易员恢复正常状态"
                );
                event(source, request.getMessageId(), "MEM.004.002", "BRANCH_RELATION",
                    original + "->" + current, "REVOKED",
                    branchRelationSnapshot(
                        mapText(before, "relation_type"),
                        original,
                        current,
                        relationEffectiveDate(before),
                        mapText(before, "relation_status")
                    ),
                    branchRelationSnapshot(
                        relationType,
                        original,
                        current,
                        effectiveDate,
                        "REVOKED"
                    ),
                    properties.getSuccessCode(), "机构新原承接关系已撤销");
                continue;
            }
            if (!"CC00".equals(relationType) && !"CC01".equals(relationType)) {
                throw new BusinessValidationException(
                    "BRANCH_RELATION_TYPE_INVALID",
                    "承接关系变更类型必须为 CC00、CC01 或 CC02"
                );
            }
            Map<String, Object> before = "CC01".equals(relationType)
                ? subjectMapper.findActiveBranchRelation(original, current)
                : subjectMapper.findBranchRelation(relationType, original, current);
            if ("CC01".equals(relationType) && before == null) {
                throw new BusinessValidationException(
                    "BRANCH_RELATION_NOT_FOUND",
                    "待变更的承接关系不存在或已撤销：" + original + " -> " + current
                );
            }
            validateBranchRelationParties(original, current, before);
            if (before == null) {
                subjectMapper.insertBranchRelation(
                    relationType,
                    original,
                    current,
                    effectiveDate
                );
            } else if ("CC01".equals(relationType)) {
                subjectMapper.updateActiveBranchRelationEffectiveDate(
                    original,
                    current,
                    effectiveDate
                );
            } else {
                subjectMapper.updateBranchRelationEffectiveDate(
                    relationType,
                    original,
                    current,
                    effectiveDate
                );
            }
            if (!effectiveDate.isAfter(currentBusinessDate)) {
                applyBranchRelationEffect(
                    source,
                    request.getMessageId(),
                    original,
                    current,
                    effectiveDate,
                    currentBusinessDate
                );
            } else if (before != null) {
                restoreBranchIfNoEffectiveRelation(
                    source,
                    request.getMessageId(),
                    original,
                    current,
                    currentBusinessDate,
                    "承接关系生效日延后至 " + effectiveDate + "，被承接机构恢复正常状态",
                    "承接关系生效日延后至 " + effectiveDate + "，被承接机构交易员恢复正常状态"
                );
            }
            event(source, request.getMessageId(), "MEM.004.002", "BRANCH_RELATION",
                original + "->" + current,
                before == null ? "CREATED" : "UPDATED",
                before == null
                    ? null
                    : branchRelationSnapshot(
                        relationType,
                        original,
                        current,
                        relationEffectiveDate(before),
                        mapText(before, "relation_status")
                    ),
                branchRelationSnapshot(
                    relationType,
                    original,
                    current,
                    effectiveDate,
                    "ACTIVE"
                ),
                properties.getSuccessCode(), "机构新原承接关系已应用");
        }
    }

    /**
     * 切日到新营业日后，扫描并自动生效所有已到生效日的有效承接关系。
     *
     * <p>实现要点：供切日状态机在同一事务内调用；对已生效但原机构尚未注销的承接关系，
     * 同步将原机构（含交易/托管账户）置为 `ST03`、交易员置为 `INACTIVE` 并写入变更历史；
     * 已注销机构幂等跳过，不重复产生变更事件。
     *
     * @param businessDate 切日后的新票交所业务日期。
     *
     * @return 返回本次实际发生主数据状态变更（机构或交易员）的实体数量。
     */
    public int activateDueBranchRelations(LocalDate businessDate) {
        if (businessDate == null) {
            return 0;
        }
        int affectedCount = 0;
        String switchMessageId = "DATE_SWITCH:" + businessDate;
        for (Map<String, Object> relation : subjectMapper.findDueActiveBranchRelations(businessDate)) {
            String original = mapText(relation, "original_participant_code");
            String current = mapText(relation, "current_participant_code");
            LocalDate effectiveDate = relationEffectiveDate(relation);
            if (original == null || current == null || effectiveDate == null) {
                continue;
            }
            affectedCount += applyBranchRelationEffect(
                null,
                switchMessageId,
                original,
                current,
                effectiveDate,
                businessDate
            );
        }
        return affectedCount;
    }

    /**
     * 校验承接关系双方机构的存在性、有效状态、重复承接与环路约束。
     *
     * @param original 被承接机构参与者代码。
     * @param current 承接机构参与者代码。
     * @param existingSamePair 已存在的同组承接关系；首次新增时为 null。
     */
    private void validateBranchRelationParties(
        String original,
        String current,
        Map<String, Object> existingSamePair
    ) {
        BranchParticipantRecord originalBranch = subjectMapper.findBranchByParticipantCode(original);
        if (originalBranch == null) {
            throw new BusinessValidationException(
                "ORIGINAL_BRANCH_NOT_FOUND",
                "被承接机构参与者不存在：" + original
            );
        }
        BranchParticipantRecord currentBranch = subjectMapper.findBranchByParticipantCode(current);
        if (currentBranch == null) {
            throw new BusinessValidationException(
                "CURRENT_BRANCH_NOT_FOUND",
                "承接机构参与者不存在：" + current
            );
        }
        String exchangeChannel = properties.getExchangeChannelCode();
        if (exchangeChannel.equals(originalBranch.getBusinessChannelCode())
            || exchangeChannel.equals(currentBranch.getBusinessChannelCode())) {
            throw new BusinessValidationException(
                "BRANCH_RELATION_EXCHANGE_INVALID",
                "票交所本体机构不能参与新原机构承接关系"
            );
        }
        if (!isActiveBranchStatus(currentBranch.getBranchStatus())) {
            throw new BusinessValidationException(
                "CURRENT_BRANCH_NOT_ACTIVE",
                "承接机构参与者状态无效，无法承接：" + current
            );
        }
        boolean hasActiveSamePair = existingSamePair != null
            && "ACTIVE".equals(mapText(existingSamePair, "relation_status"));
        if (!hasActiveSamePair && "ST03".equals(originalBranch.getBranchStatus())) {
            throw new BusinessValidationException(
                "ORIGINAL_BRANCH_CANCELED",
                "已注销的机构参与者不能新建承接关系：" + original
            );
        }
        for (Map<String, Object> existing : subjectMapper.findActiveBranchRelationsByOriginal(original)) {
            String existingCurrent = mapText(existing, "current_participant_code");
            if (existingCurrent != null && !existingCurrent.equals(current)) {
                throw new BusinessValidationException(
                    "ORIGINAL_BRANCH_ALREADY_TAKEN_OVER",
                    "被承接机构已存在指向其他机构的有效承接关系：" + original + " -> " + existingCurrent
                );
            }
        }
        if (createsBranchRelationCycle(original, current)) {
            throw new BusinessValidationException(
                "BRANCH_RELATION_CYCLE_INVALID",
                "承接关系不能形成循环引用：" + original + " -> " + current
            );
        }
    }

    /**
     * 判断新增或变更 `original -> current` 承接关系后是否会在有效承接链上形成环路。
     */
    private boolean createsBranchRelationCycle(String original, String current) {
        Set<String> visited = new LinkedHashSet<String>();
        List<String> frontier = new ArrayList<String>();
        visited.add(current);
        frontier.add(current);
        for (int depth = 0; depth < 10 && !frontier.isEmpty(); depth++) {
            List<String> nextFrontier = new ArrayList<String>();
            for (String node : frontier) {
                for (Map<String, Object> relation : subjectMapper.findActiveBranchRelationsByOriginal(node)) {
                    String next = mapText(relation, "current_participant_code");
                    if (next == null || next.isEmpty()) {
                        continue;
                    }
                    if (original.equals(next)) {
                        return true;
                    }
                    if (visited.add(next)) {
                        nextFrontier.add(next);
                    }
                }
            }
            frontier = nextFrontier;
        }
        return false;
    }

    /**
     * 承接关系生效后把被承接机构（含交易/托管账户）及其交易员置为注销/停用状态并记录变更历史。
     *
     * <p>规范要求不调整票据基本信息和历史行为，因此这里只改机构主数据和用户状态；
     * 未来生效的关系在生效日到达前不改状态。
     *
     * @param source 触发本次生效的报文实例；由切日自动触发时为 null。
     * @param messageId 关联报文标识或切日任务标识。
     * @param originalParticipantCode 被承接机构参与者代码。
     * @param currentParticipantCode 承接机构参与者代码。
     * @param effectiveDate 承接关系生效日期。
     * @param businessDate 当前判定的票交所业务日期。
     *
     * @return 返回本次实际更新的机构和交易员记录总数。
     */
    private int applyBranchRelationEffect(
        MessageRecord source,
        String messageId,
        String originalParticipantCode,
        String currentParticipantCode,
        LocalDate effectiveDate,
        LocalDate businessDate
    ) {
        if (effectiveDate.isAfter(businessDate)) {
            return 0;
        }
        int affected = 0;
        String branchReason = source == null
            ? "承接关系到期自动生效（" + originalParticipantCode + " -> " + currentParticipantCode
                + "，生效日 " + effectiveDate + "），被承接机构及其交易/托管账户已注销"
            : "承接关系生效（" + originalParticipantCode + " -> " + currentParticipantCode
                + "），被承接机构及其交易/托管账户已注销";
        String traderReason = source == null
            ? "承接关系到期自动生效（" + originalParticipantCode + " -> " + currentParticipantCode
                + "，生效日 " + effectiveDate + "），被承接机构交易员已停用"
            : "承接关系生效（" + originalParticipantCode + " -> " + currentParticipantCode
                + "），被承接机构交易员已停用";
        for (BranchParticipantRecord branch : subjectMapper.findBranches()) {
            boolean virtualAssetBranch = "5".equals(branch.getBranchType());
            boolean needsCancel = originalParticipantCode.equals(branch.getParticipantCode())
                && (!"ST03".equals(branch.getBranchStatus())
                    || (!virtualAssetBranch
                        && (!"ST03".equals(branch.getTransactionAccountStatus())
                            || !"ST03".equals(branch.getCustodyAccountStatus()))));
            if (needsCancel) {
                BranchParticipantRecord beforeSnapshot =
                    copy(branch, BranchParticipantRecord.class);
                branch.setBranchStatus("ST03");
                if (!virtualAssetBranch) {
                    branch.setTransactionAccountStatus("ST03");
                    branch.setCustodyAccountStatus("ST03");
                }
                subjectMapper.updateBranch(branch);
                event(
                    source,
                    messageId,
                    "MEM.004.002",
                    "BRANCH",
                    branch.getBusinessChannelCode() + ":" + branch.getParticipantCode(),
                    "CANCELED",
                    beforeSnapshot,
                    branch,
                    properties.getSuccessCode(),
                    branchReason
                );
                affected++;
            }
        }
        for (BranchTraderRecord trader : subjectMapper.findTraders()) {
            if (originalParticipantCode.equals(trader.getParticipantCode())
                && !"INACTIVE".equals(trader.getUserStatus())
                && !"US04".equals(trader.getUserStatus())) {
                BranchTraderRecord beforeSnapshot =
                    copy(trader, BranchTraderRecord.class);
                trader.setUserStatus("US04");
                subjectMapper.updateTrader(trader);
                event(
                    source,
                    messageId,
                    "MEM.004.002",
                    "TRADER",
                    trader.getBusinessChannelCode() + ":" + trader.getParticipantCode()
                        + ":" + trader.getUserId(),
                    "CANCELED",
                    beforeSnapshot,
                    trader,
                    properties.getSuccessCode(),
                    traderReason
                );
                affected++;
            }
        }
        return affected;
    }

    /**
     * 当承接关系被撤销或生效日延后到未来、且原机构已无其他已生效承接关系时，
     * 恢复被联动注销的原机构（含交易/托管账户）及交易员状态并写入变更历史。
     */
    private void restoreBranchIfNoEffectiveRelation(
        MessageRecord source,
        String messageId,
        String originalParticipantCode,
        String currentParticipantCode,
        LocalDate businessDate,
        String branchReason,
        String traderReason
    ) {
        if (subjectMapper.findEffectiveBranchRelationByOriginal(
            originalParticipantCode,
            businessDate
        ) != null) {
            return;
        }
        for (BranchParticipantRecord branch : subjectMapper.findBranches()) {
            boolean virtualAssetBranch = "5".equals(branch.getBranchType());
            if (originalParticipantCode.equals(branch.getParticipantCode())
                && ("ST03".equals(branch.getBranchStatus())
                    || "ST03".equals(branch.getTransactionAccountStatus())
                    || "ST03".equals(branch.getCustodyAccountStatus()))) {
                BranchParticipantRecord beforeSnapshot =
                    copy(branch, BranchParticipantRecord.class);
                branch.setBranchStatus("ST01");
                if (virtualAssetBranch) {
                    branch.setTransactionAccountStatus(null);
                    branch.setCustodyAccountStatus(null);
                } else {
                    branch.setTransactionAccountStatus("ST01");
                    branch.setCustodyAccountStatus("ST01");
                }
                subjectMapper.updateBranch(branch);
                event(
                    source,
                    messageId,
                    "MEM.004.002",
                    "BRANCH",
                    branch.getBusinessChannelCode() + ":" + branch.getParticipantCode(),
                    "UPDATED",
                    beforeSnapshot,
                    branch,
                    properties.getSuccessCode(),
                    branchReason
                );
            }
        }
        for (BranchTraderRecord trader : subjectMapper.findTraders()) {
            if (originalParticipantCode.equals(trader.getParticipantCode())
                && ("INACTIVE".equals(trader.getUserStatus())
                    || "US04".equals(trader.getUserStatus()))) {
                BranchTraderRecord beforeSnapshot =
                    copy(trader, BranchTraderRecord.class);
                trader.setUserStatus("US01");
                subjectMapper.updateTrader(trader);
                event(
                    source,
                    messageId,
                    "MEM.004.002",
                    "TRADER",
                    trader.getBusinessChannelCode() + ":" + trader.getParticipantCode()
                        + ":" + trader.getUserId(),
                    "UPDATED",
                    beforeSnapshot,
                    trader,
                    properties.getSuccessCode(),
                    traderReason
                );
            }
        }
    }

    /**
     * 处理分支机构涉及的主数据、权属或并发状态变更。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     */
    private BranchParticipantRecord maintainBranch(
        MessageRecord source,
        ParsedXmlMessage request
    ) {
        Document document = parser.parse(request);
        Element info = parser.firstChild(parser.mainBody(document), "Brinfo");
        if (info == null) {
            throw new BusinessValidationException("BRANCH_INFO_MISSING", "缺少机构参与者维护信息");
        }
        String channelCode = required(info, "MbrId", "业务办理渠道代码");
        requireSenderChannel(source, channelCode);
        BusinessChannelRecord channel = subjectMapper.findChannel(channelCode);
        if (channel == null) {
            throw new BusinessValidationException(
                "CHANNEL_NOT_FOUND",
                "业务办理渠道未报备：" + channelCode
            );
        }
        if (!isChannelActive(channel)) {
            throw new BusinessValidationException(
                "CHANNEL_INACTIVE",
                "业务办理渠道已停用，不允许发起机构参与者维护：" + channelCode
            );
        }
        String participantCode = required(info, "MainBrId", "维护机构参与者代码");
        BranchParticipantRecord before = subjectMapper.findBranch(
            channelCode,
            participantCode
        );
        BranchParticipantRecord beforeSnapshot =
            copy(before, BranchParticipantRecord.class);
        if (before == null) {
            throw new BusinessValidationException(
                "BRANCH_NOT_FOUND",
                "待维护机构参与者不存在：" + participantCode
            );
        }
        if ("ST03".equals(before.getBranchStatus())) {
            throw new BusinessValidationException(
                "BRANCH_CANCELED",
                "已注销机构参与者不允许维护：" + participantCode
            );
        }
        if ("ST02".equals(before.getBranchStatus())) {
            throw new BusinessValidationException(
                "BRANCH_INACTIVE",
                "已停用机构参与者不允许维护：" + participantCode
            );
        }
        Element changes = parser.firstChild(parser.mainBody(document), "InfElmt");
        if (changes == null) {
            throw new BusinessValidationException("BRANCH_CHANGES_MISSING", "缺少机构参与变更字段");
        }
        boolean changed = false;
        if (text(changes, "CorpRep") != null) {
            before.setLegalRepresentative(text(changes, "CorpRep"));
            changed = true;
        }
        if (text(changes, "RegCap") != null) {
            before.setRegisteredCapital(decimal(changes, "RegCap"));
            changed = true;
        }
        if (text(changes, "Addr") != null) {
            before.setAddress(text(changes, "Addr"));
            changed = true;
        }
        if (text(changes, "Attn") != null) {
            before.setContactName(text(changes, "Attn"));
            changed = true;
        }
        if (text(changes, "Tel") != null) {
            before.setContactPhone(text(changes, "Tel"));
            changed = true;
        }
        if (text(changes, "FxCd") != null) {
            before.setFax(text(changes, "FxCd"));
            changed = true;
        }
        if (text(changes, "ZpCd") != null) {
            before.setPostCode(text(changes, "ZpCd"));
            changed = true;
        }
        if (text(changes, "Note") != null) {
            before.setNote(text(changes, "Note"));
            changed = true;
        }
        if (text(changes, "Email") != null) {
            before.setEmail(validateEmail(text(changes, "Email")));
            changed = true;
        }
        String leiCode = extensionValue(parser.mainBody(document), "LEIcode");
        if (leiCode != null) {
            if (!leiCode.matches("[A-Za-z0-9]{20}")) {
                throw new BusinessValidationException(
                    "LEI_CODE_INVALID",
                    "LEI 码必须为 20 位字母或数字"
                );
            }
            before.setLeiCode(leiCode);
            changed = true;
        }
        if (!changed) {
            throw new BusinessValidationException(
                "BRANCH_CHANGES_EMPTY",
                "机构参与者维护至少填写一项变更字段"
            );
        }
        before.setChangeType("AT02");
        before.setOperatorType("OT02");
        if (subjectMapper.updateBranch(before) != 1) {
            throw new BusinessValidationException("BRANCH_MAINTENANCE_FAILED", "机构参与者维护失败");
        }
        event(source, request.getMessageId(), "MEM.006.001", "BRANCH",
            channelCode + ":" + participantCode, "UPDATED", beforeSnapshot, before,
            properties.getSuccessCode(), "机构参与者信息维护成功");
        return before;
    }

    /**
     * 处理企业涉及的主数据、权属或并发状态变更。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     */
    private String maintainEnterprise(MessageRecord source, ParsedXmlMessage request) {
        Document document = parser.parse(request);
        Element main = parser.mainBody(document);
        String channelCode = required(
            parser.firstChild(main, "RgstInf"),
            "AppBrId",
            "登记申请人业务办理渠道"
        );
        requireSenderChannel(source, channelCode);
        BusinessChannelRecord channel = subjectMapper.findChannel(channelCode);
        if (channel == null) {
            throw new BusinessValidationException(
                "CHANNEL_NOT_FOUND",
                "业务办理渠道未报备：" + channelCode
            );
        }
        if (!isChannelActive(channel)) {
            throw new BusinessValidationException(
                "CHANNEL_INACTIVE",
                "业务办理渠道已停用，不允许发起企业客户信息维护报文 MEM.007.001：" + channelCode
            );
        }
        if (!isMem007ChannelTypeAllowed(channel.getChannelType())) {
            throw new BusinessValidationException(
                "CHANNEL_TYPE_NOT_ALLOWED",
                "当前渠道类别不允许发起企业客户信息维护报文 MEM.007.001：" + channel.getChannelType()
            );
        }
        Element businessInfo = parser.firstChild(main, "BusiInf");
        String changeType = required(businessInfo, "ChgCtgy", "企业维护类型");
        Element corpAttr = parser.firstChild(main, "CorpAttr");
        String socCode = required(corpAttr, "SocCode", "统一社会信用代码");

        // 票交所 CustChgCd：CC00 客户信息新增登记、CC01 客户信息维护登记、
        // CC02 客户信息注销登记；不能按“01 新增、02 修改、00 注销”的直觉映射。
        if ("CC00".equals(changeType)) {
            return addEnterprise(source, request, channelCode, main, corpAttr, socCode);
        } else if ("CC01".equals(changeType)) {
            maintainExistingEnterprise(
                source,
                request,
                channelCode,
                main,
                businessInfo,
                corpAttr,
                socCode
            );
            return null;
        } else if ("CC02".equals(changeType)) {
            deactivateEnterprise(source, request, channelCode, main, businessInfo, corpAttr, socCode);
            return null;
        } else {
            throw new BusinessValidationException(
                "CUSTOMER_CHANGE_TYPE_INVALID",
                "不支持的企业维护类型：" + changeType
            );
        }
    }

    /**
     * 新增企业记录，并补齐主键、时间或状态等持久化字段。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；把新建记录写入数据库并保留业务关联。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param channelCode CPES 参与机构渠道代码。
     * @param main main对象，类型为 `Element`，作为“addEnterprise”处理的输入。
     * @param corpAttr corpattr对象，类型为 `Element`，作为“addEnterprise”处理的输入。
     * @param socCode 社会统一信用代码。
     */
    private String addEnterprise(
        MessageRecord source,
        ParsedXmlMessage request,
        String channelCode,
        Element main,
        Element corpAttr,
        String socCode
    ) {
        if (subjectMapper.findEnterpriseBySoc(channelCode, socCode) != null) {
            throw new BusinessValidationException(
                "CUSTOMER_ALREADY_EXISTS",
                "企业在当前渠道已报备：" + socCode
            );
        }
        List<Element> accounts = parser.children(main, "CorpAcctInf");
        if (accounts.isEmpty()) {
            throw new BusinessValidationException(
                "SETTLEMENT_ACCOUNT_REQUIRED",
                "企业新增登记至少报备一个银行结算账户"
            );
        }
        requireSingleAccountOperation(accounts);
        for (Element account : accounts) {
            if (!"OT01".equals(required(account, "AcctOperTp", "账户操作类型"))) {
                throw new BusinessValidationException(
                    "CUSTOMER_ADD_ACCOUNT_OPERATION_INVALID",
                    "客户信息新增登记时结算账户操作类型只能为 OT01"
                );
            }
        }
        EnterpriseCustomerRecord enterprise = new EnterpriseCustomerRecord();
        enterprise.setBusinessChannelCode(channelCode);
        enterprise.setSocCode(socCode);
        enterprise.setCustomerName(required(corpAttr, "Name", "企业名称"));
        enterprise.setSubjectIdentifier("ENT" + socCode);
        enterprise.setCustomerStatus("ACTIVE");
        enterprise.setReportedDate(businessDateProvider.currentDate());
        applyEnterpriseFields(enterprise, main);
        subjectMapper.insertEnterprise(enterprise);

        EnterpriseTicketAccountRecord ticketAccount = new EnterpriseTicketAccountRecord();
        ticketAccount.setEnterpriseId(enterprise.getId());
        ticketAccount.setBusinessChannelCode(channelCode);
        ticketAccount.setAccountNo(enterprise.getSubjectIdentifier());
        ticketAccount.setAccountStatus("ACTIVE");
        ticketAccount.setEffectiveFrom(LocalDateTime.now(clock));
        subjectMapper.insertTicketAccount(ticketAccount);
        saveAttachments(enterprise, main);

        for (Element accountElement : accounts) {
            saveSettlementAccount(
                source,
                request,
                enterprise,
                accountElement,
                "OT01"
            );
        }
        validateBackupClearingRule(enterprise);
        event(source, request.getMessageId(), "MEM.007.001", "ENTERPRISE",
            channelCode + ":" + socCode, "CREATED", null, enterprise,
            properties.getSuccessCode(), "企业客户新增成功");
        return isSupplyChainChannel(channelCode) ? enterprise.getSubjectIdentifier() : null;
    }

    /**
     * 处理现有企业涉及的主数据、权属或并发状态变更。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；读取处理所需的票据、报文、业务案例或交易关系；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param channelCode CPES 参与机构渠道代码。
     * @param main main对象，类型为 `Element`，作为“maintainExistingEnterprise”处理的输入。
     * @param businessInfo 业务info对象，类型为 `Element`，作为“maintainExistingEnterprise”处理的输入。
     * @param corpAttr corpattr对象，类型为 `Element`，作为“maintainExistingEnterprise”处理的输入。
     * @param socCode 社会统一信用代码。
     */
    private void maintainExistingEnterprise(
        MessageRecord source,
        ParsedXmlMessage request,
        String channelCode,
        Element main,
        Element businessInfo,
        Element corpAttr,
        String socCode
    ) {
        EnterpriseCustomerRecord enterprise = subjectMapper.findEnterpriseBySoc(
            channelCode,
            socCode
        );
        if (enterprise == null) {
            throw new BusinessValidationException(
                "ENTERPRISE_NOT_REPORTED",
                "企业未报备：" + socCode
            );
        }
        if ("CANCELED".equals(enterprise.getCustomerStatus())) {
            throw new BusinessValidationException(
                "ENTERPRISE_CANCELED",
                "已注销企业不允许维护：" + socCode
            );
        }
        String subclass = required(businessInfo, "SubChgCtgy", "企业维护子类");
        String operation = required(businessInfo, "SCOperTp", "企业维护子类操作类型");
        if ("OT03".equals(operation) && hasAnyEnterpriseDetailNode(main)) {
            throw new BusinessValidationException(
                "CUSTOMER_DELETE_NODE_NOT_ALLOWED",
                "企业子类删除操作（OT03）不允许携带明细信息节点"
            );
        }
        EnterpriseCustomerRecord before = copy(
            enterprise,
            EnterpriseCustomerRecord.class
        );
        if ("SC01".equals(subclass)) {
            if (!"OT02".equals(operation)) {
                throw new BusinessValidationException(
                    "CUSTOMER_DELETE_INVALID",
                    "客户信息不允许通过维护子类直接删除"
                );
            }
            required(corpAttr, "Name", "企业名称");
            applyCustomerAttribute(enterprise, corpAttr);
            if (subjectMapper.updateEnterprise(enterprise) != 1) {
                throw new BusinessValidationException(
                    "CUSTOMER_UPDATE_FAILED",
                    "企业客户信息更新失败"
                );
            }
        } else if ("SC02".equals(subclass)) {
            if ("OT03".equals(operation)) {
                enterprise.setCustomerScale(null);
                enterprise.setIndustryCode(null);
                enterprise.setAgricultureFlag(null);
                enterprise.setGreenFlag(null);
                enterprise.setCustomerType(null);
                enterprise.setTechnologyFlag(null);
            } else if ("OT02".equals(operation)) {
                Element properties = parser.firstChild(main, "CorpProp");
                if (properties == null) {
                    throw new BusinessValidationException(
                        "CUSTOMER_PROPERTY_MISSING",
                        "客户属性信息维护缺少 CorpProp"
                    );
                }
                applyCustomerProperties(enterprise, properties);
            } else {
                throw new BusinessValidationException("CUSTOMER_PROP_OPERATION_INVALID", "客户属性操作类型无效");
            }
            subjectMapper.updateEnterprise(enterprise);
        } else if ("SC03".equals(subclass)) {
            if ("OT03".equals(operation)) {
                enterprise.setCreditRating(null);
                enterprise.setRatingSubject(null);
                enterprise.setRatingDueDate(null);
            } else if ("OT02".equals(operation)) {
                Element rating = parser.firstChild(main, "CorpCdtRatgsInf");
                if (rating == null) {
                    throw new BusinessValidationException(
                        "CUSTOMER_CREDIT_INFO_MISSING",
                        "客户信用信息维护缺少 CorpCdtRatgsInf"
                    );
                }
                applyCreditRating(enterprise, rating);
            } else {
                throw new BusinessValidationException("CUSTOMER_CREDIT_OPERATION_INVALID", "客户信用操作类型无效");
            }
            subjectMapper.updateEnterprise(enterprise);
        } else if ("SC04".equals(subclass)) {
            if ("OT03".equals(operation)) {
                deleteAllSettlementAccounts(enterprise);
            } else if ("OT02".equals(operation)) {
                List<Element> accounts = parser.children(main, "CorpAcctInf");
                if (accounts.isEmpty()) {
                    throw new BusinessValidationException(
                        "SETTLEMENT_ACCOUNT_MISSING",
                        "结算账户维护至少填写一个账户操作"
                    );
                }
                requireSingleAccountOperation(accounts);
                List<Element> orderedAccounts = orderSettlementAccountOperations(enterprise, accounts);
                for (Element account : orderedAccounts) {
                    saveSettlementAccount(
                        source,
                        request,
                        enterprise,
                        account,
                        required(account, "AcctOperTp", "账户操作类型")
                    );
                }
                validateBackupClearingRule(enterprise);
            } else {
                throw new BusinessValidationException("CUSTOMER_ACCOUNT_OPERATION_INVALID", "结算账户操作类型无效");
            }
        } else if ("SC05".equals(subclass)) {
            if ("OT03".equals(operation)) {
                enterprise.setLegalRepresentativeName(null);
                enterprise.setLegalRepresentativeDocType(null);
                enterprise.setLegalRepresentativeDocNo(null);
            } else if ("OT02".equals(operation)) {
                Element person = parser.firstChild(main, "PsnInf");
                if (person == null) {
                    throw new BusinessValidationException(
                        "LEGAL_REPRESENTATIVE_MISSING",
                        "法定代表人信息维护缺少 PsnInf"
                    );
                }
                String personDocType = text(person, "DocTp");
                String personDocNo = text(person, "DocNb");
                requirePaired(personDocType, personDocNo, "法定代表人证件类型和证件号码");
                enterprise.setLegalRepresentativeName(text(person, "Name"));
                enterprise.setLegalRepresentativeDocType(personDocType);
                enterprise.setLegalRepresentativeDocNo(personDocNo);
            } else {
                throw new BusinessValidationException("LEGAL_REPRESENTATIVE_OPERATION_INVALID", "法定代表人操作类型无效");
            }
            subjectMapper.updateEnterprise(enterprise);
        } else if ("SC06".equals(subclass)) {
            if (!"OT02".equals(operation)) {
                throw new BusinessValidationException(
                    "CUSTOMER_ATTACHMENT_OPERATION_INVALID",
                    "附件信息集合只允许修改操作"
                );
            }
            Element collection = parser.firstChild(main, "AttInfCol");
            if (collection == null) {
                throw new BusinessValidationException(
                    "CUSTOMER_ATTACHMENT_MISSING",
                    "附件信息集合维护缺少 AttInfCol"
                );
            }
            subjectMapper.deleteAttachmentsByEnterpriseId(enterprise.getId());
            saveAttachments(enterprise, main);
        } else {
            throw new BusinessValidationException(
                "CUSTOMER_SUBCLASS_INVALID",
                "不支持的企业维护子类：" + subclass
            );
        }
        event(source, request.getMessageId(), "MEM.007.001", "ENTERPRISE",
            channelCode + ":" + socCode, "UPDATED", before, enterprise,
            properties.getSuccessCode(), "企业客户信息维护成功");
    }

    /**
     * 处理企业涉及的主数据、权属或并发状态变更。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；读取处理所需的票据、报文、业务案例或交易关系；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param channelCode CPES 参与机构渠道代码。
     * @param corpAttr corpattr对象，类型为 `Element`，作为“deactivateEnterprise”处理的输入。
     * @param socCode 社会统一信用代码。
     */
    private void deactivateEnterprise(
        MessageRecord source,
        ParsedXmlMessage request,
        String channelCode,
        Element main,
        Element businessInfo,
        Element corpAttr,
        String socCode
    ) {
        if (text(businessInfo, "SubChgCtgy") != null
            || text(businessInfo, "SCOperTp") != null
            || hasAnyEnterpriseDetailNode(main)) {
            throw new BusinessValidationException(
                "CUSTOMER_CANCEL_NODE_NOT_ALLOWED",
                "企业客户注销登记（CC02）不允许填写维护子类或客户明细节点"
            );
        }
        EnterpriseCustomerRecord enterprise = subjectMapper.findEnterpriseBySoc(
            channelCode,
            socCode
        );
        if (enterprise == null) {
            throw new BusinessValidationException("ENTERPRISE_NOT_REPORTED", "企业未报备");
        }
        if ("CANCELED".equals(enterprise.getCustomerStatus())) {
            throw new BusinessValidationException(
                "ENTERPRISE_CANCELED",
                "企业已注销，不能重复注销：" + socCode
            );
        }
        if (subjectMapper.countActiveSettlementAccounts(enterprise.getId()) > 0) {
            throw new BusinessValidationException(
                "SETTLEMENT_ACCOUNTS_NOT_DELETED",
                "企业注销前必须删除全部银行结算账户"
            );
        }
        if (subjectMapper.countUnsettledBillsForEnterprise(
                channelCode,
                socCode,
                enterprise.getSubjectIdentifier()
            ) > 0) {
            throw new BusinessValidationException(
                "UNSETTLED_BUSINESS_EXISTS",
                "企业存在未结清票据或未完成业务，不能注销"
            );
        }
        EnterpriseCustomerRecord before = copy(
            enterprise,
            EnterpriseCustomerRecord.class
        );
        enterprise.setCustomerStatus("CANCELED");
        subjectMapper.updateEnterprise(enterprise);
        for (EnterpriseTicketAccountRecord account : subjectMapper.findTicketAccounts()) {
            if (enterprise.getId().equals(account.getEnterpriseId())
                && "ACTIVE".equals(account.getAccountStatus())) {
                account.setAccountStatus("CANCELED");
                account.setEffectiveTo(LocalDateTime.now(clock));
                subjectMapper.updateTicketAccount(account, "ACTIVE");
            }
        }
        event(source, request.getMessageId(), "MEM.007.001", "ENTERPRISE",
            channelCode + ":" + socCode, "CANCELED", before, enterprise,
            properties.getSuccessCode(), "企业客户注销成功");
    }

    /**
     * 保存`saveSettlementAccount`记录，并在写入前补齐业务案例、报文实例和状态关联。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；读取处理所需的票据、报文、业务案例或交易关系；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param enterprise 企业对象，类型为 `EnterpriseCustomerRecord`，作为“saveSettlementAccount”处理的输入。
     * @param element element对象，类型为 `Element`，作为“saveSettlementAccount”处理的输入。
     * @param operation operation字符串值，具体格式由对应协议字段约束。
     */
    /**
     * 保存企业附件集合；调用方负责在整体覆盖前清理旧附件。
     *
     * @param enterprise 企业记录。
     * @param main 报文体 MainBody。
     */
    private void saveAttachments(EnterpriseCustomerRecord enterprise, Element main) {
        Element collection = parser.firstChild(main, "AttInfCol");
        if (collection == null) {
            return;
        }
        for (Element attachment : parser.children(collection, "AttInf")) {
            EnterpriseAttachmentRecord record = new EnterpriseAttachmentRecord();
            record.setEnterpriseId(enterprise.getId());
            record.setBusinessChannelCode(enterprise.getBusinessChannelCode());
            record.setAttType(required(attachment, "AttType", "附件类型"));
            record.setAttBatchNo(required(attachment, "AttBtNo", "附件批次号"));
            record.setAttachmentStatus("ACTIVE");
            record.setRegistrationDate(businessDateProvider.currentDate());
            subjectMapper.insertAttachment(record);
        }
    }

    private void saveSettlementAccount(
        MessageRecord source,
        ParsedXmlMessage request,
        EnterpriseCustomerRecord enterprise,
        Element element,
        String operation
    ) {
        String accountNo = required(element, "Acct", "银行结算账号");
        String openBankId = required(element, "AcctSvcr", "开户行行号");
        requireSameLegalEntityAccount(enterprise.getBusinessChannelCode(), openBankId);
        EnterpriseSettlementAccountRecord existing =
            subjectMapper.findSettlementAccountByChannel(
                enterprise.getBusinessChannelCode(),
                accountNo,
                openBankId
            );
        if ("OT01".equals(operation)) {
            if (existing != null) {
                if (enterprise.getId().equals(existing.getEnterpriseId())
                    && "DELETED".equals(existing.getAccountStatus())) {
                    applySettlementAccount(existing, element);
                    existing.setRegistrationDate(businessDate(request));
                    existing.setAccountStatus("ACTIVE");
                    subjectMapper.updateSettlementAccount(existing);
                    return;
                }
                throw new BusinessValidationException(
                    "SETTLEMENT_ACCOUNT_DUPLICATE",
                    "银行结算账户唯一键已存在：" + accountNo + "/" + openBankId
                );
            }
            EnterpriseSettlementAccountRecord account =
                new EnterpriseSettlementAccountRecord();
            account.setEnterpriseId(enterprise.getId());
            account.setBusinessChannelCode(enterprise.getBusinessChannelCode());
            account.setAccountNo(accountNo);
            account.setOpenBankId(openBankId);
            applySettlementAccount(account, element);
            account.setRegistrationDate(businessDate(request));
            account.setAccountStatus("ACTIVE");
            subjectMapper.insertSettlementAccount(account);
        } else if ("OT02".equals(operation)) {
            if (existing == null
                || !enterprise.getId().equals(existing.getEnterpriseId())
                || "DELETED".equals(existing.getAccountStatus())) {
                throw new BusinessValidationException(
                    "SETTLEMENT_ACCOUNT_NOT_FOUND",
                    "待修改银行结算账户不存在"
                );
            }
            boolean wasBackup = "1".equals(existing.getBackupClearingFlag());
            applySettlementAccount(existing, element);
            if (wasBackup
                && !"1".equals(existing.getBackupClearingFlag())
                && !isBankTakenOver(existing.getOpenBankId())
                && subjectMapper.countSettlementAccountDirectReferences(
                    existing.getAccountNo()
                ) > 0) {
                throw new BusinessValidationException(
                    "ACCOUNT_REFERENCED_BY_UNSETTLED_BUSINESS",
                    "原备用清算路径账户存在在途清算业务，不能取消备用清算标识"
                );
            }
            subjectMapper.updateSettlementAccount(existing);
        } else if ("OT03".equals(operation)) {
            if (existing == null
                || !enterprise.getId().equals(existing.getEnterpriseId())
                || "DELETED".equals(existing.getAccountStatus())) {
                throw new BusinessValidationException(
                    "SETTLEMENT_ACCOUNT_NOT_FOUND",
                    "待删除银行结算账户不存在"
                );
            }
            deleteSettlementAccount(enterprise, existing);
        } else {
            throw new BusinessValidationException(
                "SETTLEMENT_ACCOUNT_OPERATION_INVALID",
                "账户操作类型必须为 OT01/OT02/OT03，当前为 " + operation
            );
        }
    }

    /**
     * 判断企业客户维护报文中是否携带任意客户属性、评级、账户、法人代表或附件明细节点。
     *
     * @param main 报文 MainBody 节点。
     *
     * @return 存在任意明细节点时返回 true。
     */
    private boolean hasAnyEnterpriseDetailNode(Element main) {
        return parser.firstChild(main, "CorpProp") != null
            || parser.firstChild(main, "CorpCdtRatgsInf") != null
            || !parser.children(main, "CorpAcctInf").isEmpty()
            || parser.firstChild(main, "PsnInf") != null
            || parser.firstChild(main, "AttInfCol") != null;
    }

    /**
     * 判断结算账户开户行对应的机构参与者是否已有生效的 MEM.004 承接关系。
     *
     * @param openBankId 12 位大额支付系统行号。
     *
     * @return 开户行机构已被有效承接时返回 true。
     */
    private boolean isBankTakenOver(String openBankId) {
        if (openBankId == null || openBankId.trim().isEmpty()) {
            return false;
        }
        LocalDate today = businessDateProvider.currentDate();
        for (BranchParticipantRecord branch : subjectMapper.findBranches()) {
            boolean matchesBank = openBankId.equals(branch.getSystemBankCode())
                || (branch.getParticipantCode() != null
                    && ("000" + branch.getParticipantCode()).equals(openBankId));
            if (matchesBank
                && subjectMapper.findEffectiveBranchRelationByOriginal(
                    branch.getParticipantCode(),
                    today
                ) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * 删除或失效`deleteSettlementAccount`记录，同时保持账户、企业或业务案例的关联约束。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；读取处理所需的票据、报文、业务案例或交易关系；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param enterprise 企业对象，类型为 `EnterpriseCustomerRecord`，作为“deleteSettlementAccount”处理的输入。
     * @param account 账户对象，类型为 `EnterpriseSettlementAccountRecord`，作为“deleteSettlementAccount”处理的输入。
     */
    private void deleteSettlementAccount(
        EnterpriseCustomerRecord enterprise,
        EnterpriseSettlementAccountRecord account
    ) {
        int activeCount = subjectMapper.countActiveSettlementAccounts(enterprise.getId());
        boolean backup = "1".equals(account.getBackupClearingFlag());
        boolean supplyChain = isSupplyChainChannel(enterprise.getBusinessChannelCode());
        if (supplyChain) {
            if (subjectMapper.countActiveBackupClearingAccounts(enterprise.getId()) == 0) {
                throw new BusinessValidationException(
                    "BACKUP_CLEARING_ACCOUNT_REQUIRED",
                    "供应链平台企业必须保留一个备用清算路径账户"
                );
            }
            if (backup && activeCount > 1) {
                throw new BusinessValidationException(
                    "BACKUP_ACCOUNT_DELETE_ORDER_INVALID",
                    "备用清算路径账户必须最后删除"
                );
            }
            if (!backup && activeCount <= 1) {
                throw new BusinessValidationException(
                    "BACKUP_ACCOUNT_DELETE_ORDER_INVALID",
                    "删除非备用清算账户后不能使备用清算账户缺失"
                );
            }
        }
        int references = supplyChain && activeCount > 1 && !backup
            ? subjectMapper.countSettlementAccountDirectReferences(account.getAccountNo())
            : subjectMapper.countAccountReferences(
                account.getAccountNo(),
                enterprise.getSubjectIdentifier()
            );
        if (references > 0) {
            throw new BusinessValidationException(
                "ACCOUNT_REFERENCED_BY_UNSETTLED_BUSINESS",
                "账户关联未结清票据、质押、贴现、追索或待清算业务，不能删除"
            );
        }
        subjectMapper.updateSettlementStatus(account.getId(), "DELETED", businessDateProvider.currentDate());
    }

    /**
     * 删除或失效`deleteAllSettlementAccounts`记录，同时保持账户、企业或业务案例的关联约束。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；读取处理所需的票据、报文、业务案例或交易关系；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param enterprise 企业对象，类型为 `EnterpriseCustomerRecord`，作为“deleteAllSettlementAccounts”处理的输入。
     */
    private void deleteAllSettlementAccounts(EnterpriseCustomerRecord enterprise) {
        List<EnterpriseSettlementAccountRecord> activeAccounts =
            new ArrayList<EnterpriseSettlementAccountRecord>();
        for (EnterpriseSettlementAccountRecord account : subjectMapper.findSettlementAccounts()) {
            if (enterprise.getId().equals(account.getEnterpriseId())
                && "ACTIVE".equals(account.getAccountStatus())) {
                if (subjectMapper.countAccountReferences(
                        account.getAccountNo(),
                        enterprise.getSubjectIdentifier()
                    ) > 0) {
                    throw new BusinessValidationException(
                        "ACCOUNT_REFERENCED_BY_UNSETTLED_BUSINESS",
                        "账户关联未结清票据、质押、贴现、追索或待清算业务，不能删除"
                    );
                }
                activeAccounts.add(account);
            }
        }
        for (EnterpriseSettlementAccountRecord account : activeAccounts) {
            subjectMapper.updateSettlementStatus(
                account.getId(),
                "DELETED",
                businessDateProvider.currentDate()
            );
        }
    }

    /**
     * 构造`EnterpriseQuery`应答，按原报文关系生成确认或结果通知。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String answerEnterpriseQuery(
        MessageRecord source,
        ParsedXmlMessage request
    ) {
        Document document = parser.parse(request);
        Element main = parser.mainBody(document);
        Element applicant = parser.firstChild(main, "PrtPtInf");
        String channelCode = required(applicant, "AppBrId", "查询申请人渠道");
        requireSenderChannel(source, channelCode);
        BusinessChannelRecord queryChannel = subjectMapper.findChannel(channelCode);
        if (queryChannel != null
            && ("MT06".equals(queryChannel.getChannelType()) || "B2B".equals(queryChannel.getChannelType()))) {
            throw new BusinessValidationException(
                "CHANNEL_TYPE_NOT_ALLOWED",
                "B2B 平台渠道不允许发起业务参与者信息查询报文 MEM.008.001"
            );
        }
        String directParticipant = parser.optionalText(applicant, "DrtPtcptInf", "PtcptId");
        boolean supplyChain = isSupplyChainChannel(channelCode);
        if (supplyChain) {
            if (!"0".equals(directParticipant)) {
                throw new BusinessValidationException(
                    "SUPPLY_CHAIN_PARTICIPANT_INVALID",
                    "供应链平台直接业务主体识别代码必须填写且为 0"
                );
            }
        } else {
            if (directParticipant == null || directParticipant.trim().isEmpty()) {
                throw new BusinessValidationException(
                    "DIRECT_PARTICIPANT_REQUIRED",
                    "金融机构发起企业信息查询必须填写 9 位机构参与者代码（DrtPtcptInf/PtcptId）"
                );
            }
            BranchParticipantRecord queryingBranch =
                subjectMapper.findBranch(channelCode, directParticipant.trim());
            if (queryingBranch == null
                || "ST03".equals(queryingBranch.getBranchStatus())
                || "ST02".equals(queryingBranch.getBranchStatus())) {
                throw new BusinessValidationException(
                    "QUERY_PARTICIPANT_INVALID",
                    "查询申请人机构参与者不存在或非有效状态：" + directParticipant.trim()
                );
            }
        }
        String socCode = required(
            parser.firstChild(main, "PrtPtInfs"),
            "SocCode",
            "被查询企业统一社会信用代码"
        );
        Element businessQuery = parser.firstChild(main, "BusiQry");
        String queryType = required(businessQuery, "QryType", "企业查询种类");
        LocalDate queryDate = requiredDate(businessQuery, "QryDt", "企业查询日期");
        if (queryDate.isAfter(businessDateProvider.currentDate())) {
            throw new BusinessValidationException(
                "QUERY_DATE_INVALID",
                "企业查询日期不能晚于当前业务日期"
            );
        }
        EnterpriseCustomerRecord enterprise =
            subjectMapper.findEnterpriseBySoc(channelCode, socCode);
        String resultCode;
        String resultMessage;
        String responseXml;
        String responseId = messageIdService.nextExchangeMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        if (enterprise == null) {
            resultCode = properties.getFailureCode();
            resultMessage = "企业未在当前业务办理渠道报备";
            responseXml = xmlWriter.mem009Failure(
                responseId,
                now,
                request.getMessageId(),
                request.getMessageCreatedAt(),
                resultCode,
                resultMessage
            );
        } else if ("CT01".equals(queryType)) {
            List<EnterpriseSettlementAccountRecord> accounts =
                scopedAccounts(channelCode, enterprise.getId(), directParticipant, supplyChain);
            if (accounts.isEmpty()) {
                resultCode = properties.getFailureCode();
                resultMessage = "企业无有效结算账户";
                responseXml = xmlWriter.mem009Failure(
                    responseId,
                    now,
                    request.getMessageId(),
                    request.getMessageCreatedAt(),
                    resultCode,
                    resultMessage
                );
            } else {
                resultCode = properties.getSuccessCode();
                resultMessage = "企业账户信息查询成功";
                responseXml = xmlWriter.mem009Accounts(
                    responseId,
                    now,
                    request.getMessageId(),
                    request.getMessageCreatedAt(),
                    resultCode,
                    resultMessage,
                    enterprise,
                    accounts,
                    isSupplyChainChannel(channelCode)
                );
            }
        } else if ("CT02".equals(queryType)) {
            if ("CANCELED".equals(enterprise.getCustomerStatus())) {
                resultCode = properties.getFailureCode();
                resultMessage = "企业已注销";
                responseXml = xmlWriter.mem009Failure(
                    responseId,
                    now,
                    request.getMessageId(),
                    request.getMessageCreatedAt(),
                    resultCode,
                    resultMessage
                );
            } else {
                resultCode = properties.getSuccessCode();
                resultMessage = "企业基本信息查询成功";
                responseXml = xmlWriter.mem009Basic(
                    responseId,
                    now,
                    request.getMessageId(),
                    request.getMessageCreatedAt(),
                    resultCode,
                    resultMessage,
                    enterprise,
                    subjectMapper.findAttachmentsByEnterpriseId(enterprise.getId())
                );
            }
        } else {
            throw new BusinessValidationException(
                "QUERY_TYPE_INVALID",
                "企业查询种类必须为 CT01 或 CT02"
            );
        }
        MessageRecord response = generateDownWithId(
            source,
            "MEM.009.001",
            responseId,
            responseXml,
            "MEM_QUERY_RESPONSE",
            channelCode
        );
        boolean succeeded = properties.getSuccessCode().equals(resultCode);
        event(source, request.getMessageId(), "MEM.008.001", "ENTERPRISE",
            channelCode + ":" + socCode, succeeded ? "QUERIED" : "REJECTED", null,
            Collections.singletonMap("responseMessageId", response.getId()),
            resultCode, resultMessage);
        messageMapper.markProcessed(
            source.getId(),
            succeeded ? "COMPLETED" : "REJECTED",
            succeeded ? "ENTERPRISE_QUERY_ANSWERED" : "ENTERPRISE_QUERY_FAILED",
            resultCode,
            null
        );
        return succeeded ? "query answered: " + queryType : "rejected: " + resultMessage;
    }

    /**
     * 构造`CreditQuery`应答，按原报文关系生成确认或结果通知。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；读取处理所需的票据、报文、业务案例或交易关系；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String answerCreditQuery(MessageRecord source, ParsedXmlMessage request) {
        Document document = parser.parse(request);
        Element main = parser.mainBody(document);
        Element applicant = parser.firstChild(main, "PrtPtInf");
        String channelCode = required(applicant, "AppBrId", "信用查询申请人渠道");
        requireSenderChannel(source, channelCode);
        BusinessChannelRecord creditChannel = subjectMapper.findChannel(channelCode);
        if (creditChannel != null
            && ("MT06".equals(creditChannel.getChannelType()) || "B2B".equals(creditChannel.getChannelType()))) {
            throw new BusinessValidationException(
                "CHANNEL_TYPE_NOT_ALLOWED",
                "B2B 平台渠道不允许发起支付信用查询报文 MEM.011.001"
            );
        }
        if (parser.firstChild(applicant, "NoDrtPtcptInf") != null
            && parser.firstChild(main, "SgntrMk") == null) {
            throw new BusinessValidationException(
                "SIGN_MARK_REQUIRED",
                "企业发起支付信用查询必须填写签名标识 SgntrMk"
            );
        }
        String applicantIdentifier = parser.participantIdentifier(applicant);
        String creditType = required(main, "CdtInfType", "信用信息分类");
        Element draft = parser.firstChild(main, "DraftBasicInf");
        String packageNo = required(draft, "CdNo", "信用查询票据包号");
        String subrangeText = text(draft, "CdRange");
        BillRecord bill = resolveBillForCreditQuery(packageNo, subrangeText);
        if (bill == null) {
            throw new BusinessValidationException("BILL_NOT_FOUND", "信用查询票据不存在：" + packageNo);
        }
        BigDecimal queryAmount = decimal(draft, "CdAmt");
        if (queryAmount == null
            || bill.getFaceAmount() == null
            || queryAmount.compareTo(bill.getFaceAmount()) != 0) {
            throw new BusinessValidationException(
                "CREDIT_QUERY_AMOUNT_MISMATCH",
                "信用查询票据金额与票据主档不一致"
            );
        }
        validateBillSubrange(subrangeText, bill);
        validateCreditQueryEligibility(creditType, channelCode, applicantIdentifier, bill);
        List<CreditQuerySubject> subjects = resolveCreditQuerySubjects(
            creditType,
            channelCode,
            applicantIdentifier,
            bill
        );
        if (subjects.isEmpty()) {
            throw new BusinessValidationException(
                "CREDIT_QUERY_SUBJECT_MISSING",
                "未找到可返回支付信用信息的被查询主体"
            );
        }

        LocalDate snapshotDate = businessDateProvider.currentDate().minusDays(1);
        Map<String, Object> query = new LinkedHashMap<String, Object>();
        query.put("applicationMessageInstanceId", source.getId());
        query.put("messageId", request.getMessageId());
        query.put("queryChannelCode", channelCode);
        query.put("querySubjectIdentifier", applicantIdentifier);
        query.put("creditInformationType", creditType);
        query.put("packageNo", packageNo);
        query.put("subrange", subrangeText);
        query.put("queryStatus", "APPROVED");
        query.put("snapshotDate", snapshotDate);
        subjectMapper.insertCreditQueryRequest(query);
        Long requestId = ((Number) query.get("id")).longValue();

        List<Map<String, Object>> snapshotRows = new ArrayList<Map<String, Object>>();
        Map<String, Map<String, Object>> snapshots =
            new LinkedHashMap<String, Map<String, Object>>();
        LocalDate today = businessDateProvider.currentDate();
        for (CreditQuerySubject subject : subjects) {
            enrichCreditQuerySubject(subject);
            List<String> snapshotIdentifiers = collectSnapshotIdentifiers(subject, today);
            Map<String, Object> criteria = new LinkedHashMap<String, Object>();
            criteria.put("subjectIdentifier", subject.getParticipantIdentifier());
            criteria.put("subjectIdentifiers", snapshotIdentifiers);
            criteria.put("thisYearStart", LocalDate.of(today.getYear(), 1, 1));
            criteria.put("lastYearStart", LocalDate.of(today.getYear() - 1, 1, 1));
            criteria.put("fiveYearStart", LocalDate.of(today.getYear() - 5, 1, 1));
            criteria.put("asOfDate", today);
            criteria.put("asOfStart", today.atStartOfDay());
            Map<String, Object> snapshot = subjectMapper.buildCreditSnapshot(criteria);
            if (snapshot == null) {
                snapshot = new LinkedHashMap<String, Object>();
            }
            snapshots.put(xmlWriter.subjectKey(subject), snapshot);
            snapshotRows.add(snapshot);
        }

        String responseId = messageIdService.nextExchangeMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String responseXml = xmlWriter.mem012(
            responseId,
            now,
            request.getMessageId(),
            request.getMessageCreatedAt(),
            properties.getSuccessCode(),
            "支付信用查询成功",
            subjects,
            snapshots
        );
        MessageRecord response = generateDownWithId(
            source,
            "MEM.012.001",
            responseId,
            responseXml,
            "CREDIT_QUERY_RESPONSE",
            channelCode
        );

        List<Map<String, Object>> resultRows = new ArrayList<Map<String, Object>>();
        for (int index = 0; index < subjects.size(); index++) {
            CreditQuerySubject subject = subjects.get(index);
            Map<String, Object> snapshot = snapshotRows.get(index);
            Map<String, Object> result = new LinkedHashMap<String, Object>();
            result.put("requestId", requestId);
            String queriedSoc = subjectSocCode(subject);
            String queriedName = subjectName(subject);
            result.put(
                "queriedSocCode",
                queriedSoc == null || queriedSoc.trim().isEmpty()
                    ? subject.getParticipantIdentifier()
                    : queriedSoc
            );
            result.put(
                "queriedName",
                queriedName == null || queriedName.trim().isEmpty()
                    ? subject.getParticipantIdentifier()
                    : queriedName
            );
            result.put("acceptedAmountThisYear", snapshotValue(snapshot, "acceptedAmountThisYear"));
            result.put("acceptedAmountSinceLastYear", snapshotValue(snapshot, "acceptedAmountSinceLastYear"));
            result.put("acceptedAmountLastFiveYears", snapshotValue(snapshot, "acceptedAmountLastFiveYears"));
            result.put("acceptanceBalance", snapshotValue(snapshot, "acceptanceBalance"));
            result.put("overdueAmountThisYear", BigDecimal.ZERO);
            result.put("overdueAmountSinceLastYear", BigDecimal.ZERO);
            result.put("overdueAmountLastFiveYears", BigDecimal.ZERO);
            result.put("overdueBalance", BigDecimal.ZERO);
            result.put("responseMessageInstanceId", response.getId());
            subjectMapper.insertCreditQueryResult(result);
            resultRows.add(result);
        }
        Map<String, Object> eventResult = new LinkedHashMap<String, Object>();
        eventResult.put("requestId", requestId);
        eventResult.put("responseMessageInstanceId", response.getId());
        eventResult.put("subjects", resultRows);
        event(source, request.getMessageId(), "MEM.011.001", "CREDIT_QUERY",
            packageNo, "QUERIED", null, eventResult,
            properties.getSuccessCode(), "支付信用 T-1 快照已生成");
        messageMapper.markProcessed(
            source.getId(),
            "COMPLETED",
            "CREDIT_QUERY_ANSWERED",
            properties.getSuccessCode(),
            null
        );
        return "credit query answered";
    }

    /**
     * 按 CdtInfType 解析支付信用被查询主体。
     *
     * <p>实现要点：CI01 返回业务发起方和承兑人，CI02 返回上一手背书人和承兑人，
     * CI03 返回出质人和承兑人，CI04 只返回承兑人本人；同一主体只返回一次。
     *
     * @param creditType 信用信息分类。
     * @param channelCode 查询申请人渠道。
     * @param applicantIdentifier 查询申请人主体识别代码。
     * @param bill 查询票据。
     *
     * @return 返回去重后的被查询主体列表。
     */
    private List<CreditQuerySubject> resolveCreditQuerySubjects(
        String creditType,
        String channelCode,
        String applicantIdentifier,
        BillRecord bill
    ) {
        List<CreditQuerySubject> subjects = new ArrayList<CreditQuerySubject>();
        Set<String> keys = new LinkedHashSet<String>();
        if ("CI04".equals(creditType)) {
            addCreditSubject(
                subjects,
                keys,
                creditSubject(channelCode, applicantIdentifier)
            );
            return subjects;
        }
        if ("CI01".equals(creditType)) {
            Map<String, Object> businessCase = findPendingBusinessCaseForBill(bill);
            String initiator = mapText(businessCase, "initiator_participant_code");
            String initiatorChannel = branchChannel(initiator);
            addCreditSubject(
                subjects,
                keys,
                creditSubject(
                    initiatorChannel == null
                        ? bill.getCurrentHolderChannelCode()
                        : initiatorChannel,
                    initiator
                )
            );
        } else if ("CI02".equals(creditType)) {
            Map<String, Object> endorsement =
                subjectMapper.findLatestAcceptedEndorsement(bill.getId());
            if (endorsement == null) {
                throw new BusinessValidationException(
                    "NO_PREVIOUS_ENDORSER",
                    "票据不存在已签收的上一手背书记录"
                );
            }
            String endorser = mapText(endorsement, "endorser_participant_identifier");
            if (endorser == null) {
                endorser = mapText(endorsement, "endorser_participant_code");
            }
            String endorserChannel = mapText(endorsement, "endorser_channel_code");
            addCreditSubject(
                subjects,
                keys,
                creditSubject(
                    endorserChannel == null
                        ? bill.getCurrentHolderChannelCode()
                        : endorserChannel,
                    endorser
                )
            );
        } else if ("CI03".equals(creditType)) {
            Map<String, Object> pledge = subjectMapper.findActivePledge(bill.getId());
            String pledgor = mapText(pledge, "pledgor_participant_identifier");
            if (pledgor == null) {
                pledgor = mapText(pledge, "pledgor_participant_code");
            }
            String pledgorChannel = mapText(pledge, "pledgor_channel_code");
            addCreditSubject(
                subjects,
                keys,
                creditSubject(
                    pledgorChannel == null
                        ? bill.getCurrentHolderChannelCode()
                        : pledgorChannel,
                    pledgor
                )
            );
        } else {
            throw new BusinessValidationException(
                "CREDIT_INFORMATION_TYPE_INVALID",
                "信用信息分类必须为 CI01、CI02、CI03 或 CI04"
            );
        }
        addCreditSubject(
            subjects,
            keys,
            creditSubject(
                bill.getAcceptorChannelCode(),
                bill.getAcceptorParticipantIdentifier()
            )
        );
        return subjects;
    }

    /**
     * 构造被查询主体，并沿承接关系解析为当前机构。
     *
     * @param channelCode 主体所属渠道。
     * @param identifier 主体识别代码。
     *
     * @return 返回企业和机构二选一的主体对象。
     */
    private CreditQuerySubject creditSubject(String channelCode, String identifier) {
        if (identifier == null || identifier.trim().isEmpty()) {
            throw new BusinessValidationException(
                "CREDIT_QUERY_SUBJECT_MISSING",
                "被查询主体识别代码为空"
            );
        }
        String resolvedCode = eligibilityService.resolveParticipantCode(identifier);
        BranchParticipantRecord branch = subjectMapper.findBranchByParticipantCode(resolvedCode);
        CreditQuerySubject subject = new CreditQuerySubject();
        if (branch != null) {
            subject.setChannelCode(branch.getBusinessChannelCode());
            subject.setParticipantIdentifier(branch.getParticipantCode());
            subject.setBranch(branch);
            return subject;
        }
        EnterpriseCustomerRecord enterprise = subjectMapper.findEnterpriseByIdentifier(
            channelCode,
            identifier
        );
        if (enterprise == null && !resolvedCode.equals(identifier)) {
            enterprise = subjectMapper.findEnterpriseByIdentifier(channelCode, resolvedCode);
        }
        if (enterprise == null) {
            throw new BusinessValidationException(
                "QUERIED_ENTERPRISE_NOT_FOUND",
                "被查询企业或机构主数据不存在：" + identifier
            );
        }
        subject.setChannelCode(channelCode);
        subject.setParticipantIdentifier(identifier);
        subject.setEnterprise(enterprise);
        return subject;
    }

    /**
     * 添加被查询主体并按“渠道|识别代码”去重。
     *
     * @param subjects 目标主体列表。
     * @param keys 已添加主体键。
     * @param subject 待添加主体。
     */
    private void addCreditSubject(
        List<CreditQuerySubject> subjects,
        Set<String> keys,
        CreditQuerySubject subject
    ) {
        String key = subject.getChannelCode() + "|" + subject.getParticipantIdentifier();
        if (keys.add(key)) {
            subjects.add(subject);
        }
    }

    /**
     * 查询机构参与者代码所属渠道。
     *
     * @param participantCode 机构参与者代码。
     *
     * @return 返回渠道代码；机构不存在时返回 null。
     */
    private String branchChannel(String participantCode) {
        if (participantCode == null || participantCode.isEmpty()) {
            return null;
        }
        BranchParticipantRecord branch =
            subjectMapper.findBranchByParticipantCode(participantCode);
        return branch == null ? null : branch.getBusinessChannelCode();
    }

    /**
     * 读取被查询主体的统一社会信用代码。
     *
     * @param subject 被查询主体。
     *
     * @return 返回企业信用代码或机构信用代码。
     */
    private String subjectSocCode(CreditQuerySubject subject) {
        if (subject.getEnterprise() != null) {
            return subject.getEnterprise().getSocCode();
        }
        return subject.getBranch() == null ? null : subject.getBranch().getSocCode();
    }

    /**
     * 读取被查询主体名称。
     *
     * @param subject 被查询主体。
     *
     * @return 返回企业名称或机构中文全称。
     */
    private String subjectName(CreditQuerySubject subject) {
        if (subject.getEnterprise() != null) {
            return subject.getEnterprise().getCustomerName();
        }
        return subject.getBranch() == null ? null : subject.getBranch().getFullNameZh();
    }

    /**
     * 判断查询申请人是否匹配指定主体识别代码。
     *
     * @param applicantIdentifier 查询申请人识别代码。
     * @param expectedIdentifier 期望的主体识别代码。
     *
     * @return 匹配时返回 true。
     */
    private boolean matchesSubject(String applicantIdentifier, String expectedIdentifier) {
        if (expectedIdentifier == null || expectedIdentifier.isEmpty()) {
            return false;
        }
        if (expectedIdentifier.equals(applicantIdentifier)) {
            return true;
        }
        String branchChannel = branchChannel(expectedIdentifier);
        if (branchChannel != null) {
            BranchParticipantRecord branch =
                subjectMapper.findBranchByParticipantCode(expectedIdentifier);
            return branch != null
                && branch.getBusinessChannelCode().equals(branchChannel)
                && applicantIdentifier.equals(branch.getParticipantCode());
        }
        return false;
    }

    /**
     * 执行`LimitedRecourse`的完整业务步骤，协调业务记录、票据状态和应答；任一步失败都会终止当前处理。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；读取处理所需的票据、报文、业务案例或交易关系；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     */
    private void processLimitedRecourse(
        MessageRecord source,
        ParsedXmlMessage request
    ) {
        Document document = parser.parse(request);
        Element main = parser.mainBody(document);
        Element person = parser.firstChild(main, "PsnInf");
        String channelCode = required(person, "AppBrId", "补充登记渠道");
        requireSenderChannel(source, channelCode);
        requireLimitedRecourseChannel(channelCode);
        Element indirect = parser.firstChild(person, "NoDrtPtcptInf");
        if (indirect == null) {
            // 企业登记有限追索时，非直接业务主体信息必填，不能只填 DrtPtcptInf。
            throw new BusinessValidationException(
                "LIMITED_RECOURSE_NON_DIRECT_REQUIRED",
                "企业登记有限追索时非直接业务主体信息必填"
            );
        }
        String participantIdentifier = parser.participantIdentifier(person);
        String distributionType = parser.optionalText(indirect, "DistTp");
        ParticipantReference.IdentificationType identificationType =
            "DT01".equals(distributionType)
                ? ParticipantReference.IdentificationType.TICKET_ACCOUNT
                : ("DT02".equals(distributionType)
                    ? ParticipantReference.IdentificationType.BANK_ACCOUNT
                    : ParticipantReference.IdentificationType.SOCIAL_CODE);
        EnterpriseCustomerRecord enterprise =
            eligibilityService.validateIndirectParticipant(
                channelCode,
                participantIdentifier,
                identificationType,
                parser.optionalText(indirect, "BrAcctInf", "OpenBrId")
            );
        if (enterprise == null) {
            throw new BusinessValidationException(
                "ENTERPRISE_NOT_REPORTED",
                "企业未在当前业务办理渠道报备"
            );
        }
        String declaredName = text(indirect, "Name");
        if (declaredName != null
            && enterprise.getCustomerName() != null
            && !declaredName.equals(enterprise.getCustomerName())) {
            throw new BusinessValidationException(
                "ENTERPRISE_NAME_MISMATCH",
                "报文中的企业名称与渠道已报备企业名称不一致"
            );
        }
        String declaredSoc = text(indirect, "SocCode");
        if (declaredSoc != null
            && enterprise.getSocCode() != null
            && !declaredSoc.equals(enterprise.getSocCode())) {
            throw new BusinessValidationException(
                "ENTERPRISE_SOC_CODE_MISMATCH",
                "报文中的统一社会信用代码与渠道已报备企业不一致"
            );
        }
        String socCode = enterprise.getSocCode();
        Element supplementInfo = parser.firstChild(main, "BusiInf");
        String itemCode = required(supplementInfo, "BusiItem", "补充登记事项");
        String content = required(supplementInfo, "BusiValue", "补充登记事项内容");
        if (!"LMTREC".equals(itemCode)
            || (!"SS01".equals(content)
                && !"SS02".equals(content)
                && !"SS03".equals(content))) {
            throw new BusinessValidationException(
                "LIMITED_RECOURSE_VALUE_INVALID",
                "有限追索事项只允许 SS01、SS02、SS03"
            );
        }
        if (parser.firstChild(main, "RgtBrInf") != null
            || parser.firstChild(supplementInfo, "BusiValidPrd") != null
            || parser.firstChild(main, "AttInfCol") != null) {
            throw new BusinessValidationException(
                "LIMITED_RECOURSE_FIELD_NOT_ALLOWED",
                "有限追索登记事项不允许填写登记机构、业务有效期或附件信息"
            );
        }
        EnterpriseSupplementRecord current =
            subjectMapper.findSupplementForChannel(enterprise.getId(), channelCode, itemCode);
        EnterpriseSupplementRecord beforeSupplement =
            copy(current, EnterpriseSupplementRecord.class);
        if ("SS01".equals(content)) {
            if (subjectMapper.countSignedChannelsBySoc(socCode, itemCode) > 0) {
                throw new BusinessValidationException(
                    "LIMITED_RECOURSE_ALREADY_SIGNED",
                    "企业已通过其他渠道签署有限追索承诺函"
                );
            }
            List<EnterpriseCustomerRecord> forwarded =
                new ArrayList<EnterpriseCustomerRecord>();
            for (EnterpriseCustomerRecord reported :
                subjectMapper.findEnterprisesBySoc(socCode)) {
                if (!"ACTIVE".equals(reported.getCustomerStatus())
                    || !channelParticipatesLimitedRecourse(
                        reported.getBusinessChannelCode()
                    )) {
                    continue;
                }
                EnterpriseSupplementRecord signed = new EnterpriseSupplementRecord();
                signed.setEnterpriseId(reported.getId());
                signed.setBusinessChannelCode(reported.getBusinessChannelCode());
                signed.setItemCode(itemCode);
                signed.setItemContent(content);
                signed.setItemStatus("SIGNED");
                signed.setSignedChannelCode(channelCode);
                signed.setSponsorChannelCode(channelCode);
                signed.setWhitelistFlag("0");
                signed.setEffectiveFrom(businessDateProvider.currentDate());
                subjectMapper.insertSupplement(signed);
                forwarded.add(reported);
            }
            for (EnterpriseCustomerRecord reported : forwarded) {
                String messageId = messageIdService.nextExchangeMessageId();
                EnterpriseSettlementAccountRecord bankAccount = null;
                String openBranchId = null;
                if (!isSupplyChainChannel(reported.getBusinessChannelCode())) {
                    bankAccount = subjectMapper.findActiveSettlementAccountByEnterprise(
                        reported.getId(),
                        reported.getBusinessChannelCode()
                    );
                    openBranchId = resolveOpenBranchIdForAccount(
                        reported.getBusinessChannelCode(),
                        bankAccount
                    );
                }
                String xml = xmlWriter.mem013(
                    messageId,
                    LocalDateTime.now(clock),
                    reported.getBusinessChannelCode(),
                    reported,
                    bankAccount,
                    openBranchId,
                    content
                );
                generateDownWithId(
                    source,
                    "MEM.013.001",
                    messageId,
                    xml,
                    "LIMITED_RECOURSE_NOTICE",
                    reported.getBusinessChannelCode()
                );
            }
        } else if ("SS02".equals(content)) {
            if (current == null) {
                EnterpriseSupplementRecord signedElsewhere = findActiveSignedSupplement(
                    socCode,
                    itemCode
                );
                if (signedElsewhere == null) {
                    throw new BusinessValidationException(
                        "LIMITED_RECOURSE_CONFIRM_INVALID",
                        "企业未签署承诺函或当前渠道已确认参与"
                    );
                }
                EnterpriseSupplementRecord confirmed = new EnterpriseSupplementRecord();
                confirmed.setEnterpriseId(enterprise.getId());
                confirmed.setBusinessChannelCode(channelCode);
                confirmed.setItemCode(itemCode);
                confirmed.setItemContent(content);
                confirmed.setItemStatus("CONFIRMED");
                confirmed.setSignedChannelCode(signedElsewhere.getSignedChannelCode());
                confirmed.setSponsorChannelCode(signedElsewhere.getSponsorChannelCode());
                confirmed.setWhitelistFlag("1");
                confirmed.setWhitelistEffectiveDate(businessDateProvider.currentDate().plusDays(1));
                confirmed.setEffectiveFrom(businessDateProvider.currentDate());
                subjectMapper.insertSupplement(confirmed);
                current = confirmed;
            } else if (current.getSignedChannelCode() == null
                || "CONFIRMED".equals(current.getItemStatus())) {
                throw new BusinessValidationException(
                    "LIMITED_RECOURSE_CONFIRM_INVALID",
                    "企业未签署承诺函或当前渠道已确认参与"
                );
            } else {
                current.setItemContent(content);
                current.setItemStatus("CONFIRMED");
                current.setWhitelistFlag("1");
                current.setWhitelistEffectiveDate(businessDateProvider.currentDate().plusDays(1));
                subjectMapper.updateSupplement(current);
            }
        } else {
            if (current == null
                || !"CONFIRMED".equals(current.getItemStatus())
                || !channelCode.equals(current.getSponsorChannelCode())) {
                throw new BusinessValidationException(
                    "LIMITED_RECOURSE_EXIT_INVALID",
                    "退出有限追索必须由主办渠道发起且企业已在白名单"
                );
            }
            if (current.getWhitelistEffectiveDate() != null
                && current.getWhitelistEffectiveDate()
                    .isAfter(businessDateProvider.currentDate())) {
                throw new BusinessValidationException(
                    "LIMITED_RECOURSE_WHITELIST_NOT_EFFECTIVE",
                    "有限追索白名单尚未到 T+1 生效日"
                );
            }
            if (subjectMapper.countActiveRepurchaseDiscounts(
                    enterprise.getSubjectIdentifier()
                ) > 0) {
                throw new BusinessValidationException(
                    "REPURCHASE_DISCOUNT_OUTSTANDING",
                    "企业存在回购式贴现待赎回业务，不能退出有限追索"
                );
            }
            LocalDate exitEffectiveDate = businessDateProvider.currentDate().plusDays(1);
            List<EnterpriseSupplementRecord> allChannelSupplements =
                subjectMapper.findSupplementsBySocAndItem(socCode, itemCode);
            for (EnterpriseSupplementRecord item : allChannelSupplements) {
                if ("EXITED".equals(item.getItemStatus())) {
                    continue;
                }
                item.setItemContent(content);
                item.setItemStatus("EXITED");
                item.setWhitelistFlag("0");
                item.setWhitelistEffectiveDate(exitEffectiveDate);
                subjectMapper.updateSupplement(item);
            }
            current.setItemContent(content);
            current.setItemStatus("EXITED");
            current.setWhitelistFlag("0");
            current.setWhitelistEffectiveDate(exitEffectiveDate);
        }
        event(source, request.getMessageId(), "MEM.013.001", "ENTERPRISE_SUPPLEMENT",
            channelCode + ":" + socCode + ":" + itemCode, content,
            beforeSupplement, current, properties.getSuccessCode(),
            "有限追索补充登记处理成功");
    }

    /**
     * 执行主动管理的完整业务步骤，协调业务记录、票据状态和应答；任一步失败都会终止当前处理。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；读取处理所需的票据、报文、业务案例或交易关系；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     */
    private void processActiveManagement(
        MessageRecord source,
        ParsedXmlMessage request
    ) {
        Document document = parser.parse(request);
        Element main = parser.mainBody(document);
        Element businessInfo = parser.firstChild(main, "AcmtBizInfo");
        String operation = required(businessInfo, "AcmtOperTp", "主动管理操作类型");
        String accountType = required(businessInfo, "AcmtAcctTp", "主动管理账户类型");
        String distributionType = required(businessInfo, "DistTp", "主动管理识别类型");
        Element corpAttr = parser.firstChild(main, "CorpAttr");
        String socCode = required(corpAttr, "SocCode", "企业统一社会信用代码");
        Element firstAccount = first(parser.children(main, "AcmtAcctInfo"), "主动管理账户");
        String channelCode = required(firstAccount, "AppBrId", "主动管理业务办理渠道");
        EnterpriseCustomerRecord enterprise = requireEnterprise(channelCode, socCode);
        List<ActiveManagementAccountRecord> affectedDeactivated =
            new ArrayList<ActiveManagementAccountRecord>();

        Element prpserInfo = parser.firstChild(main, "PrpserInfo");
        String reportingUser = text(prpserInfo, "PrpserUser");
        String reportingBranch = text(prpserInfo, "PrpserBrId");

        if ("1".equals(accountType)) {
            if (!"DT02".equals(distributionType)) {
                throw new BusinessValidationException(
                    "PRIMARY_ACCOUNT_TYPE_INVALID",
                    "主办账户识别类型只能为银行结算账户"
                );
            }
            if (!"1".equals(operation) && !"2".equals(operation) && !"3".equals(operation)) {
                throw new BusinessValidationException("ACTIVE_MANAGEMENT_OPERATION_INVALID", "主办账户操作类型无效");
            }
            if (parser.children(main, "AcmtAcctInfo").size() != 1) {
                throw new BusinessValidationException(
                    "PRIMARY_ACCOUNT_COUNT_INVALID",
                    "主办账户只能填报一个账户"
                );
            }
            ActiveManagementAccountRecord account = toManagementAccount(
                enterprise,
                firstAccount,
                accountType,
                distributionType,
                reportingUser,
                reportingBranch
            );
            if ("1".equals(operation)) {
                if (subjectMapper.countActiveManagementAccounts(enterprise.getId(), "1") > 0) {
                    throw new BusinessValidationException("PRIMARY_ACCOUNT_ALREADY_EXISTS", "主办账户已开通");
                }
                ActiveManagementAccountRecord existingPrimary =
                    subjectMapper.findActiveManagementAccount(
                        channelCode,
                        distributionType,
                        account.getAccountNo()
                    );
                if (existingPrimary != null) {
                    existingPrimary.setManagementAccountType("1");
                    existingPrimary.setAccountName(account.getAccountName());
                    existingPrimary.setOpenBankId(account.getOpenBankId());
                    existingPrimary.setAccountStatus("1");
                    existingPrimary.setGrantPermissions("CG00");
                    existingPrimary.setReportingDate(account.getReportingDate());
                    existingPrimary.setReportingUser(account.getReportingUser());
                    existingPrimary.setReportingBranchId(account.getReportingBranchId());
                    subjectMapper.updateActiveManagementAccount(existingPrimary);
                } else {
                    account.setGrantPermissions("CG00");
                    subjectMapper.insertActiveManagementAccount(account);
                }
            } else if ("2".equals(operation)) {
                ActiveManagementAccountRecord old = subjectMapper.findActiveManagementAccount(
                    channelCode,
                    distributionType,
                    account.getAccountNo()
                );
                if (old == null || !"1".equals(old.getManagementAccountType())
                    || !"1".equals(old.getAccountStatus())) {
                    throw new BusinessValidationException("PRIMARY_ACCOUNT_NOT_FOUND", "原主办账户不存在");
                }
                old.setAccountStatus("0");
                old.setGrantPermissions(null);
                subjectMapper.updateActiveManagementAccount(old);
                affectedDeactivated.add(old);
                Element newAccount = parser.firstChild(main, "AcmtAcctInfoNew");
                if (newAccount == null) {
                    throw new BusinessValidationException("NEW_PRIMARY_ACCOUNT_MISSING", "缺少新主办账户");
                }
                ActiveManagementAccountRecord replacement = toManagementAccount(
                    enterprise,
                    newAccount,
                    accountType,
                    distributionType,
                    reportingUser,
                    reportingBranch
                );
                ActiveManagementAccountRecord existingReplacement =
                    subjectMapper.findActiveManagementAccount(
                        replacement.getBusinessChannelCode(),
                        distributionType,
                        replacement.getAccountNo()
                    );
                if (existingReplacement != null) {
                    existingReplacement.setManagementAccountType("1");
                    existingReplacement.setAccountName(replacement.getAccountName());
                    existingReplacement.setOpenBankId(replacement.getOpenBankId());
                    existingReplacement.setAccountStatus("1");
                    existingReplacement.setGrantPermissions("CG00");
                    existingReplacement.setReportingDate(replacement.getReportingDate());
                    existingReplacement.setReportingUser(replacement.getReportingUser());
                    existingReplacement.setReportingBranchId(replacement.getReportingBranchId());
                    subjectMapper.updateActiveManagementAccount(existingReplacement);
                } else {
                    replacement.setGrantPermissions("CG00");
                    subjectMapper.insertActiveManagementAccount(replacement);
                }
            } else {
                ActiveManagementAccountRecord old = subjectMapper.findActiveManagementAccount(
                    channelCode,
                    distributionType,
                    account.getAccountNo()
                );
                if (old == null || !"1".equals(old.getManagementAccountType())
                    || !"1".equals(old.getAccountStatus())) {
                    throw new BusinessValidationException("PRIMARY_ACCOUNT_NOT_FOUND", "主办账户不存在");
                }
                if (subjectMapper.countOpenManagementAccounts(enterprise.getId()) > 1) {
                    throw new BusinessValidationException(
                        "ORDINARY_ACCOUNTS_STILL_ACTIVE",
                        "企业项下仍存在普通账户，不能关闭主动管理"
                    );
                }
                old.setAccountStatus("0");
                old.setGrantPermissions(null);
                subjectMapper.updateActiveManagementAccount(old);
                affectedDeactivated.add(old);
            }
        } else if ("2".equals(accountType)) {
            if (!"1".equals(operation) && !"3".equals(operation)) {
                throw new BusinessValidationException("ORDINARY_ACCOUNT_OPERATION_INVALID", "普通账户只支持新增或删除");
            }
            if (subjectMapper.countActiveManagementAccounts(enterprise.getId(), "1") == 0) {
                throw new BusinessValidationException("ACTIVE_MANAGEMENT_NOT_OPEN", "主动管理服务未开通");
            }
            Set<String> seen = new LinkedHashSet<String>();
            for (Element accountElement : parser.children(main, "AcmtAcctInfo")) {
                String accountNo = required(accountElement, "Acct", "普通账户账号");
                String key = distributionType + ":" + accountNo;
                if (!seen.add(key)) {
                    throw new BusinessValidationException("ORDINARY_ACCOUNT_DUPLICATE", "普通账户不允许重复");
                }
                ActiveManagementAccountRecord existing =
                    subjectMapper.findActiveManagementAccount(
                        required(accountElement, "AppBrId", "普通账户业务办理渠道"),
                        distributionType,
                        accountNo
                    );
                if ("1".equals(operation) && existing != null
                    && "1".equals(existing.getAccountStatus())) {
                    throw new BusinessValidationException("ORDINARY_ACCOUNT_ALREADY_EXISTS", "普通账户已在主动管理名单");
                }
                if ("3".equals(operation)
                    && (existing == null || !"1".equals(existing.getAccountStatus()))) {
                    throw new BusinessValidationException("ORDINARY_ACCOUNT_NOT_FOUND", "普通账户不在主动管理名单");
                }
                ActiveManagementAccountRecord account = existing == null
                    ? toManagementAccount(
                        enterprise,
                        accountElement,
                        accountType,
                        distributionType,
                        reportingUser,
                        reportingBranch
                    )
                    : existing;
                account.setManagementAccountType(accountType);
                account.setAccountStatus("1".equals(operation) ? "1" : "0");
                if ("3".equals(operation)) {
                    account.setGrantPermissions(null);
                    affectedDeactivated.add(account);
                } else if (account.getGrantPermissions() == null) {
                    account.setGrantPermissions("CG00");
                }
                if (existing == null) {
                    account.setGrantPermissions("CG00");
                    subjectMapper.insertActiveManagementAccount(account);
                } else {
                    subjectMapper.updateActiveManagementAccount(account);
                }
            }
        } else {
            throw new BusinessValidationException("ACTIVE_MANAGEMENT_ACCOUNT_TYPE_INVALID", "主动管理账户类型必须为 1 或 2");
        }
        event(source, request.getMessageId(), "PAM.001.001", "ACTIVE_MANAGEMENT",
            channelCode + ":" + socCode, "UPDATED", null,
            enterprise, properties.getSuccessCode(), "主动管理账户处理成功");
        generatePam004(source, enterprise, affectedDeactivated);
    }

    /**
     * 执行主动管理维护的完整业务步骤，协调业务记录、票据状态和应答；任一步失败都会终止当前处理。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     */
    private void processActiveManagementMaintenance(
        MessageRecord source,
        ParsedXmlMessage request
    ) {
        Document document = parser.parse(request);
        Element main = parser.mainBody(document);
        Element businessInfo = parser.firstChild(main, "AcmtBizInfo");
        String maintenanceType = required(businessInfo, "MdfTp", "主动管理维护类型");
        Element corpAttr = parser.firstChild(main, "CorpAttr");
        String socCode = required(corpAttr, "SocCode", "企业统一社会信用代码");
        Element accountInfo = parser.firstChild(main, "AcmtAcctInfo");
        String fallbackChannel = source.getSenderChannelCode();
        if (fallbackChannel == null || fallbackChannel.trim().isEmpty()) {
            fallbackChannel = properties.getParticipantA().getChannelCode();
        }
        String channelCode = accountInfo == null
            ? fallbackChannel
            : required(accountInfo, "AppBrId", "主动管理账户渠道");
        EnterpriseCustomerRecord enterprise = requireEnterprise(channelCode, socCode);
        if ("1".equals(maintenanceType)) {
            enterprise.setCustomerName(required(corpAttr, "Name", "企业名称"));
            subjectMapper.updateEnterprise(enterprise);
        } else if ("2".equals(maintenanceType)) {
            String accountNo = required(accountInfo, "Acct", "维护账户账号");
            ActiveManagementAccountRecord account = subjectMapper.findActiveManagementAccount(
                channelCode,
                text(businessInfo, "DistTp") == null ? "DT02" : text(businessInfo, "DistTp"),
                accountNo
            );
            if (account == null || !"1".equals(account.getAccountStatus())) {
                throw new BusinessValidationException("ACTIVE_MANAGEMENT_ACCOUNT_NOT_FOUND", "待维护账户未开通主动管理");
            }
            account.setAccountName(required(accountInfo, "AcctNm", "账户名称"));
            subjectMapper.updateActiveManagementAccount(account);
        } else {
            throw new BusinessValidationException("ACTIVE_MANAGEMENT_MAINTENANCE_TYPE_INVALID", "主动管理维护类型无效");
        }
        generatePam004(source, enterprise);
    }

    /**
     * 执行主动管理权限的完整业务步骤，协调业务记录、票据状态和应答；任一步失败都会终止当前处理。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     */
    private void processActiveManagementPermission(
        MessageRecord source,
        ParsedXmlMessage request
    ) {
        Document document = parser.parse(request);
        Element main = parser.mainBody(document);
        Element businessInfo = parser.firstChild(main, "AcmtBizInfo");
        String distributionType = required(businessInfo, "DistTp", "主动管理识别类型");
        Element corpAttr = parser.firstChild(main, "CorpAttr");
        String socCode = required(corpAttr, "SocCode", "企业统一社会信用代码");
        Element accountInfo = first(parser.children(main, "AcmtAcctInfo"), "主动管理账户");
        String channelCode = required(accountInfo, "AppBrId", "主动管理账户渠道");
        EnterpriseCustomerRecord enterprise = requireEnterprise(channelCode, socCode);
        String accountNo = required(accountInfo, "Acct", "主动管理账号");
        ActiveManagementAccountRecord account = subjectMapper.findActiveManagementAccount(
            channelCode,
            distributionType,
            accountNo
        );
        if (account == null || !"1".equals(account.getAccountStatus())) {
            throw new BusinessValidationException("ACTIVE_MANAGEMENT_ACCOUNT_NOT_FOUND", "待维护权限账户未开通主动管理");
        }
        String permissions = required(main, "AcctGrantInfs", "账户受限权限清单");
        if (permissions.contains("CG00") && permissions.contains("|")) {
            throw new BusinessValidationException("ACCOUNT_PERMISSION_CONFLICT", "CG00 不允许与其他受限权限同时存在");
        }
        account.setGrantPermissions(permissions);
        subjectMapper.updateActiveManagementAccount(account);
        generatePam004(source, enterprise);
    }

    /**
     * 校验`CreditQueryEligibility`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param creditType 授信类型代码。
     * @param channelCode CPES 参与机构渠道代码。
     * @param applicantIdentifier applicant相关主体识别代码。
     * @param bill 票据对象，类型为 `BillRecord`，作为“validateCreditQueryEligibility”处理的输入。
     */
    private void validateCreditQueryEligibility(
        String creditType,
        String channelCode,
        String applicantIdentifier,
        BillRecord bill
    ) {
        if ("CI01".equals(creditType)) {
            Map<String, Object> businessCase = findPendingBusinessCaseForBill(bill);
            if (businessCase == null) {
                throw new BusinessValidationException(
                    "CREDIT_QUERY_NOT_PENDING",
                    "票据当前没有待签收业务"
                );
            }
            String counterparty = mapText(businessCase, "counterparty_participant_code");
            if (!applicantMatchesCounterparty(
                    channelCode,
                    applicantIdentifier,
                    counterparty
                )) {
                throw new BusinessValidationException(
                    "CREDIT_QUERY_UNAUTHORIZED",
                    "只有待签收业务的接收方可以查询业务发起方支付信用"
                );
            }
            return;
        }
        if ("CI02".equals(creditType)) {
            String holderIdentifier = bill.getCurrentHolderParticipantIdentifier();
            if (holderIdentifier == null) {
                holderIdentifier = bill.getCurrentHolderParticipantCode();
            }
            if (!channelCode.equals(bill.getCurrentHolderChannelCode())
                || !matchesSubject(applicantIdentifier, holderIdentifier)) {
                throw new BusinessValidationException(
                    "CREDIT_QUERY_UNAUTHORIZED",
                    "只有持票人可以查询上一手背书人支付信用"
                );
            }
            return;
        }
        if ("CI03".equals(creditType)) {
            Map<String, Object> pledge = subjectMapper.findActivePledge(bill.getId());
            if (pledge == null) {
                throw new BusinessValidationException(
                    "CREDIT_QUERY_NOT_PLEDGED",
                    "票据当前没有有效质押"
                );
            }
            String pledgeeChannel = mapText(pledge, "pledgee_channel_code");
            String pledgeeIdentifier = mapText(pledge, "pledgee_participant_identifier");
            if (pledgeeIdentifier == null) {
                pledgeeIdentifier = mapText(pledge, "pledgee_participant_code");
            }
            if (!channelCode.equals(pledgeeChannel)
                || !matchesSubject(applicantIdentifier, pledgeeIdentifier)) {
                throw new BusinessValidationException(
                    "CREDIT_QUERY_UNAUTHORIZED",
                    "只有质权人可以查询出质人支付信用"
                );
            }
            return;
        }
        if ("CI04".equals(creditType)) {
            String acceptorIdentifier = bill.getAcceptorParticipantIdentifier();
            if (acceptorIdentifier == null) {
                acceptorIdentifier = bill.getAcceptorParticipantCode();
            }
            if (!channelCode.equals(bill.getAcceptorChannelCode())
                || !matchesSubject(applicantIdentifier, acceptorIdentifier)) {
                throw new BusinessValidationException(
                    "CREDIT_QUERY_UNAUTHORIZED",
                    "承兑人只能查询本人已承兑的票据"
                );
            }
            if (isUnacceptedBillStatus(bill.getBillStatus())) {
                throw new BusinessValidationException(
                    "CREDIT_QUERY_BILL_NOT_ACCEPTED",
                    "票据尚未承兑或已失效，承兑人不能发起本人支付信用查询"
                );
            }
            if (bill.getSettledFlag() != null && bill.getSettledFlag() == 1) {
                throw new BusinessValidationException(
                    "CREDIT_QUERY_BILL_SETTLED",
                    "承兑人只能查询未结清票据的本人支付信用"
                );
            }
            return;
        }
        throw new BusinessValidationException(
            "CREDIT_INFORMATION_TYPE_INVALID",
            "信用信息分类必须为 CI01、CI02、CI03 或 CI04"
        );
    }

    /**
     * 校验信用查询子票区间落在票据主档区间内。
     *
     * @param subrange 报文 CdRange。
     * @param bill 票据主档。
     */
    private void validateBillSubrange(String subrange, BillRecord bill) {
        if (subrange == null || subrange.trim().isEmpty()) {
            return;
        }
        String[] values = subrange.split(",");
        if (values.length != 2) {
            throw new BusinessValidationException(
                "CREDIT_QUERY_SUBRANGE_INVALID",
                "信用查询子票区间格式必须为“起始,截止”"
            );
        }
        try {
            long start = Long.parseLong(values[0].trim());
            long end = Long.parseLong(values[1].trim());
            if (bill.getRangeStartNo() != null && start < bill.getRangeStartNo()) {
                throw new BusinessValidationException(
                    "CREDIT_QUERY_SUBRANGE_INVALID",
                    "信用查询子票区间起始序号小于票据区间"
                );
            }
            if (bill.getRangeEndNo() != null && end > bill.getRangeEndNo()) {
                throw new BusinessValidationException(
                    "CREDIT_QUERY_SUBRANGE_INVALID",
                    "信用查询子票区间截止序号大于票据区间"
                );
            }
            if (start > end) {
                throw new BusinessValidationException(
                    "CREDIT_QUERY_SUBRANGE_INVALID",
                    "信用查询子票区间起始序号不能大于截止序号"
                );
            }
        } catch (NumberFormatException exception) {
            throw new BusinessValidationException(
                "CREDIT_QUERY_SUBRANGE_INVALID",
                "信用查询子票区间序号必须为数字"
            );
        }
    }

    /**
     * 判断查询申请人是否匹配待签收业务的接收方。
     *
     * @param channelCode 查询申请人渠道。
     * @param applicantIdentifier 查询申请人识别代码。
     * @param counterpartyCode 待签收业务接收方机构代码。
     *
     * @return 匹配时返回 true。
     */
    private boolean applicantMatchesCounterparty(
        String channelCode,
        String applicantIdentifier,
        String counterpartyCode
    ) {
        if (counterpartyCode == null || counterpartyCode.isEmpty()) {
            return false;
        }
        if (counterpartyCode.equals(applicantIdentifier)) {
            return true;
        }
        String resolvedCounterparty = eligibilityService.resolveParticipantCode(counterpartyCode);
        if (resolvedCounterparty != null && resolvedCounterparty.equals(applicantIdentifier)) {
            return true;
        }
        EnterpriseCustomerRecord applicantEnterprise =
            subjectMapper.findEnterpriseByIdentifier(channelCode, applicantIdentifier);
        if (applicantEnterprise != null
            && (counterpartyCode.equals(applicantEnterprise.getSocCode())
                || counterpartyCode.equals(applicantEnterprise.getSubjectIdentifier()))) {
            return true;
        }
        if (applicantEnterprise == null) {
            String counterpartyChannel = branchChannel(counterpartyCode);
            return counterpartyChannel != null && counterpartyChannel.equals(channelCode);
        }
        return false;
    }

    private void generatePam004(MessageRecord source, EnterpriseCustomerRecord enterprise) {
        generatePam004(source, enterprise, Collections.<ActiveManagementAccountRecord>emptyList());
    }

    /**
     * 生成主动管理状态通知 PAM.004.001，并确保关闭或删除操作时仍携带停用账户以满足 XSD 基数。
     *
     * @param source 原上行报文实例。
     * @param enterprise 企业主数据。
     * @param affectedDeactivated 本次停用或删除的账户列表。
     */
    private void generatePam004(
        MessageRecord source,
        EnterpriseCustomerRecord enterprise,
        List<ActiveManagementAccountRecord> affectedDeactivated
    ) {
        List<ActiveManagementAccountRecord> accounts =
            new ArrayList<ActiveManagementAccountRecord>();
        Set<Long> seenIds = new LinkedHashSet<Long>();
        for (ActiveManagementAccountRecord account : subjectMapper.findActiveManagementAccounts()) {
            if (enterprise.getId().equals(account.getEnterpriseId())
                && "1".equals(account.getAccountStatus())) {
                accounts.add(account);
                if (account.getId() != null) {
                    seenIds.add(account.getId());
                }
            }
        }
        if (affectedDeactivated != null) {
            for (ActiveManagementAccountRecord deactivated : affectedDeactivated) {
                if (deactivated.getId() == null || seenIds.add(deactivated.getId())) {
                    accounts.add(deactivated);
                }
            }
        }
        if (accounts.isEmpty()) {
            return;
        }
        Set<String> targetChannels = new LinkedHashSet<String>();
        targetChannels.add(enterprise.getBusinessChannelCode());
        for (ActiveManagementAccountRecord account : accounts) {
            if (account.getBusinessChannelCode() != null
                && !account.getBusinessChannelCode().trim().isEmpty()) {
                targetChannels.add(account.getBusinessChannelCode());
            }
        }
        LocalDateTime now = LocalDateTime.now(clock);
        for (String targetChannel : targetChannels) {
            String messageId = messageIdService.nextExchangeMessageId();
            String xml = xmlWriter.pam004(
                messageId,
                now,
                enterprise,
                accounts
            );
            generateDownWithId(
                source,
                "PAM.004.001",
                messageId,
                xml,
                "ACTIVE_MANAGEMENT_NOTICE",
                targetChannel
            );
        }
    }

    /**
     * 完成机构参与者维护：生成通用业务确认，并向直连渠道下发 MEM.005.002 和 MEM.002.002。
     *
     * <p>实现要点：CIM.001.002 是受理回执；MEM.005.002 定向发给机构参与者所属渠道；
     * MEM.002.002 广播给发起渠道和所有其他直连渠道。内部渠道只落库，外部渠道进入 Outbox。
     *
     * @param source 已持久化的原始报文实例。
     * @param request 已解析的上行请求。
     * @param branch 维护后的机构参与者主数据。
     *
     * @return 返回处理结果说明。
     */
    private String completeBranchMaintenance(
        MessageRecord source,
        ParsedXmlMessage request,
        BranchParticipantRecord branch
    ) {
        generateConfirmation(source, request, "机构参与者信息维护成功");
        LocalDateTime now = LocalDateTime.now(clock);
        // MEM.006 由业务办理渠道发起，后续 MEM.005 的操作人类型必须是 OT02。
        branch.setOperatorType("OT02");
        int notifications = generateBranchNotification(
            source,
            "MEM.005.002",
            branch.getBusinessChannelCode(),
            branch,
            now,
            null
        );
        Set<String> enqueuedExternalUrls = new LinkedHashSet<String>();
        for (String channelCode : directChannelCodes()) {
            notifications += generateBranchNotification(
                source,
                "MEM.002.002",
                channelCode,
                branch,
                now,
                enqueuedExternalUrls
            );
        }
        messageMapper.markProcessed(
            source.getId(),
            "COMPLETED",
            "BUSINESS_SUBJECT_MAINTAINED",
            properties.getSuccessCode(),
            null
        );
        return "机构参与者信息维护成功，已发送 " + notifications + " 条通知";
    }

    /**
     * 生成一条机构参与者通知并登记下行任务。
     *
     * @param source 已持久化的原始报文实例。
     * @param messageCode MEM.002.002 或 MEM.005.002。
     * @param targetChannel 目标业务办理渠道。
     * @param branch 维护后的机构参与者主数据。
     * @param now 报文生成时间。
     * @param enqueuedExternalUrls MEM.002 广播按回调 URL 去重集合；定向通知传 null。
     *
     * @return 固定返回 1，便于统计通知条数。
     */
    private int generateBranchNotification(
        MessageRecord source,
        String messageCode,
        String targetChannel,
        BranchParticipantRecord branch,
        LocalDateTime now,
        Set<String> enqueuedExternalUrls
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = "MEM.002.002".equals(messageCode)
            ? xmlWriter.mem002(messageId, now, branch)
            : xmlWriter.mem005(messageId, now, branch);
        if (xsdValidationService != null) {
            try {
                xsdValidationService.validate(
                    messageCode,
                    "D",
                    xml.getBytes(StandardCharsets.UTF_8)
                );
            } catch (ProtocolException exception) {
                throw new BusinessValidationException(
                    "DOWNSTREAM_NOTIFICATION_INVALID",
                    "生成下游通知报文 " + messageCode + " 失败：" + exception.getMessage()
                );
            }
        }
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            messageId,
            properties.getExchangeChannelCode(),
            targetChannel,
            properties.getExchangeChannelCode(),
            targetChannel,
            "D"
        );
        boolean external = properties.isExternalCallbackChannel(targetChannel);
        boolean shouldEnqueueExternal = external;
        if (external && enqueuedExternalUrls != null) {
            String liveUrl = endpointPolicy != null
                ? endpointPolicy.resolveEndpoint(targetChannel)
                : properties.getDownlinkEndpointUrl();
            String urlKey = liveUrl == null ? "" : liveUrl.trim();
            if (!urlKey.isEmpty() && !enqueuedExternalUrls.add(urlKey)) {
                shouldEnqueueExternal = false;
            }
        }
        MessageRecord generated = messageRecorder.recordGenerated(
            messageCode,
            xml,
            header,
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            null,
            "EXCHANGE",
            logicalDirection(targetChannel),
            shouldEnqueueExternal ? "GENERATED" : "COMPLETED"
        );
        if (shouldEnqueueExternal) {
            outboxService.enqueueToA(generated, 20);
        }
        return 1;
    }

    /**
     * 计算生成报文的逻辑方向。
     *
     * @param targetChannel 目标渠道。
     *
     * @return 机构 A 返回 EX_TO_A，其他外部渠道返回 EX_TO_EXT，内部渠道返回 EX_TO_B。
     */
    private String logicalDirection(String targetChannel) {
        if (properties.isParticipantAChannel(targetChannel)) {
            return "EX_TO_A";
        }
        return properties.isExternalCallbackChannel(targetChannel)
            ? "EX_TO_EXT"
            : "EX_TO_B";
    }

    /**
     * 收集所有直连业务办理渠道，用于 MEM.002.002 广播。
     *
     * <p>实现要点：合并渠道主数据中有效渠道、机构 A、机构 B、虚拟对手方渠道和内部渠道清单，
     * 去重并剔除票交所；动态报备渠道也会收到广播，不再只覆盖配置文件中的渠道。
     *
     * @return 返回去重后的直连渠道代码列表。
     */
    private List<String> directChannelCodes() {
        LinkedHashSet<String> codes = new LinkedHashSet<String>();
        for (BusinessChannelRecord channel : subjectMapper.findChannels()) {
            if (channel.getChannelCode() != null
                && ("ACTIVE".equals(channel.getChannelStatus())
                    || "ST01".equals(channel.getChannelStatus()))) {
                codes.add(channel.getChannelCode());
            }
        }
        codes.add(properties.getParticipantA().getChannelCode());
        codes.add(properties.getParticipantB().getChannelCode());
        if (properties.getCounterparties() != null) {
            for (SimulatorProperties.Participant participant
                : properties.getCounterparties().values()) {
                codes.add(participant.getChannelCode());
            }
        }
        if (properties.getInternalChannelCodes() != null) {
            codes.addAll(properties.getInternalChannelCodes());
        }
        codes.remove(properties.getExchangeChannelCode());
        codes.remove(null);
        codes.remove("");
        return new ArrayList<String>(codes);
    }

    /**
     * 完成业务确认：生成 CIM.001.002 并把原报文标记为完成。
     *
     * <p>实现要点：保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param message 待处理或解析的报文对象。
     *
     * @return 返回处理结果说明。
     */
    private String completeConfirmation(
        MessageRecord source,
        ParsedXmlMessage request,
        String message
    ) {
        return completeConfirmation(source, request, message, null);
    }

    /**
     * 完成业务确认并在 CIM.001.002 的 Note1 中回传可选备注（如供应链平台企业自动分配的票据账号）。
     *
     * @param source 原上行报文实例。
     * @param request 已解析请求。
     * @param message 处理结果说明。
     * @param note1 可选备注 1。
     *
     * @return 返回处理结果说明。
     */
    private String completeConfirmation(
        MessageRecord source,
        ParsedXmlMessage request,
        String message,
        String note1
    ) {
        generateConfirmation(source, request, message, note1);
        messageMapper.markProcessed(
            source.getId(),
            "COMPLETED",
            "BUSINESS_SUBJECT_MAINTAINED",
            properties.getSuccessCode(),
            null
        );
        return message;
    }

    /**
     * 更新`Notification`相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String completeNotification(MessageRecord source) {
        messageMapper.markProcessed(
            source.getId(),
            "COMPLETED",
            "MASTER_DATA_NOTIFICATION_APPLIED",
            properties.getSuccessCode(),
            null
        );
        return "master data notification applied";
    }

    /**
     * 生成确认所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param message 待处理或解析的报文对象。
     */
    private void generateConfirmation(
        MessageRecord source,
        ParsedXmlMessage request,
        String message
    ) {
        generateConfirmation(source, request, message, null);
    }

    private void generateConfirmation(
        MessageRecord source,
        ParsedXmlMessage request,
        String message,
        String note1
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = commonWriter.cim001(
            messageId,
            LocalDateTime.now(clock),
            request.getMessageId(),
            request.getMessageCreatedAt(),
            properties.getSuccessCode(),
            message,
            note1,
            null
        );
        generateDownWithId(
            source,
            "CIM.001.002",
            messageId,
            xml,
            "BUSINESS_SUBJECT_CONFIRM",
            responseChannel(source)
        );
    }

    /**
     * 生成失败确认所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param exception 待转换为 HTTP 错误响应的异常。
     */
    /**
     * 查询类报文失败时返回专用查询应答，而不是通用业务确认。
     *
     * @param source 原查询报文。
     * @param request 已解析请求。
     * @param responseCode MEM.009.001 或 MEM.012.001。
     * @param exception 业务异常。
     */
    private void generateQueryFailure(
        MessageRecord source,
        ParsedXmlMessage request,
        String responseCode,
        BusinessValidationException exception
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String resultMessage = exception.getCode() + ": " + exception.getMessage();
        String xml = "MEM.009.001".equals(responseCode)
            ? xmlWriter.mem009Failure(
                messageId,
                now,
                request.getMessageId(),
                request.getMessageCreatedAt(),
                properties.getFailureCode(),
                resultMessage
            )
            : xmlWriter.mem012(
                messageId,
                now,
                request.getMessageId(),
                request.getMessageCreatedAt(),
                properties.getFailureCode(),
                resultMessage,
                Collections.<CreditQuerySubject>emptyList(),
                Collections.<String, Map<String, Object>>emptyMap()
            );
        generateDownWithId(
            source,
            responseCode,
            messageId,
            xml,
            "MEM_QUERY_RESPONSE",
            responseChannel(source)
        );
    }

    private void generateFailureConfirmation(
        MessageRecord source,
        ParsedXmlMessage request,
        BusinessValidationException exception
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = commonWriter.cim001(
            messageId,
            LocalDateTime.now(clock),
            request.getMessageId(),
            request.getMessageCreatedAt(),
            properties.getFailureCode(),
            exception.getCode() + ": " + exception.getMessage(),
            null
        );
        generateDownWithId(
            source,
            "CIM.001.002",
            messageId,
            xml,
            "BUSINESS_SUBJECT_CONFIRM",
            responseChannel(source)
        );
    }

    /**
     * 解析业务主体下行答复的接收渠道。
     *
     * <p>实现要点：取原上行报文的发送渠道；报文缺少发送方时回退配置渠道，
     * 不再把机构 A 当作所有业务主体报文的默认接收方。
     *
     * @param source 已持久化的原始报文实例。
     *
     * @return 接收答复的业务办理渠道代码。
     */
    private String responseChannel(MessageRecord source) {
        if (source == null
            || source.getSenderChannelCode() == null
            || source.getSenderChannelCode().trim().isEmpty()) {
            return properties.getParticipantA().getChannelCode();
        }
        return source.getSenderChannelCode();
    }

    /**
     * 生成`Down`所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param messageCode CPES 报文编号。
     * @param xml xml字符串值，具体格式由对应协议字段约束。
     * @param logicalDirection logicaldirection字符串值，具体格式由对应协议字段约束。
     * @param targetChannel 实际接收渠道，用于报文头和下行目标。
     *
     * @return 返回读取、创建或更新后的 `MessageRecord` 记录。
     */
    private MessageRecord generateDown(
        MessageRecord source,
        String messageCode,
        String xml,
        String logicalDirection,
        String targetChannel
    ) {
        return generateDownWithId(
            source,
            messageCode,
            messageIdService.nextExchangeMessageId(),
            xml,
            logicalDirection,
            targetChannel
        );
    }

    /**
     * 生成`DownWithId`所需的业务对象、XML 片段或执行结果，并保存报文实例、登记下行任务。
     *
     * <p>实现要点：保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param messageCode CPES 报文编号。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param xml xml字符串值，具体格式由对应协议字段约束。
     * @param logicalDirection logicaldirection字符串值，具体格式由对应协议字段约束。
     * @param targetChannel 实际接收渠道，用于报文头和下行目标。
     *
     * @return 返回读取、创建或更新后的 `MessageRecord` 记录。
     */
    private MessageRecord generateDownWithId(
        MessageRecord source,
        String messageCode,
        String messageId,
        String xml,
        String logicalDirection,
        String targetChannel
    ) {
        String receiver = targetChannel == null || targetChannel.trim().isEmpty()
            ? properties.getParticipantA().getChannelCode()
            : targetChannel;
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            messageId,
            properties.getExchangeChannelCode(),
            receiver,
            properties.getExchangeChannelCode(),
            receiver,
            "D"
        );
        boolean external = properties.isExternalCallbackChannel(receiver);
        MessageRecord generated = messageRecorder.recordGenerated(
            messageCode,
            xml,
            header,
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            null,
            "EXCHANGE",
            logicalDirection,
            external ? "GENERATED" : "COMPLETED"
        );
        if (external) {
            outboxService.enqueueToA(generated, 1);
        }
        return generated;
    }

    /**
     * 更新`EnterpriseFields`相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param enterprise 企业对象，类型为 `EnterpriseCustomerRecord`，作为“applyEnterpriseFields”处理的输入。
     * @param main main对象，类型为 `Element`，作为“applyEnterpriseFields”处理的输入。
     */
    private void applyEnterpriseFields(
        EnterpriseCustomerRecord enterprise,
        Element main
    ) {
        applyCustomerAttribute(enterprise, parser.firstChild(main, "CorpAttr"));
        applyCustomerProperties(enterprise, parser.firstChild(main, "CorpProp"));
        applyCreditRating(enterprise, parser.firstChild(main, "CorpCdtRatgsInf"));
        Element person = parser.firstChild(main, "PsnInf");
        String personDocType = text(person, "DocTp");
        String personDocNo = text(person, "DocNb");
        requirePaired(personDocType, personDocNo, "法定代表人证件类型和证件号码");
        enterprise.setLegalRepresentativeName(text(person, "Name"));
        enterprise.setLegalRepresentativeDocType(personDocType);
        enterprise.setLegalRepresentativeDocNo(personDocNo);
    }

    /**
     * 更新`CustomerAttribute`相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param enterprise 企业对象，类型为 `EnterpriseCustomerRecord`，作为“applyCustomerAttribute”处理的输入。
     * @param corpAttr corpattr对象，类型为 `Element`，作为“applyCustomerAttribute”处理的输入。
     */
    private void applyCustomerAttribute(
        EnterpriseCustomerRecord enterprise,
        Element corpAttr
    ) {
        if (corpAttr == null) {
            return;
        }
        if (text(corpAttr, "Name") != null) {
            enterprise.setCustomerName(text(corpAttr, "Name"));
        }
        enterprise.setLccCode(text(corpAttr, "LccCode"));
        String leiCode = text(corpAttr, "LeiCode");
        if (leiCode != null && !leiCode.matches("[A-Za-z0-9]{20}")) {
            throw new BusinessValidationException(
                "LEI_CODE_INVALID",
                "LEI 码必须为 20 位字母或数字"
            );
        }
        enterprise.setLeiCode(leiCode);
        String email = text(corpAttr, "Email");
        enterprise.setEmail(email == null ? null : validateEmail(email));
        enterprise.setRegisteredAddress(text(corpAttr, "ResiAddr"));
        enterprise.setBusinessAddress(text(corpAttr, "MainBusiAddr"));
    }

    /**
     * 更新`CustomerProperties`相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param enterprise 企业对象，类型为 `EnterpriseCustomerRecord`，作为“applyCustomerProperties”处理的输入。
     * @param properties properties对象，类型为 `Element`，作为“applyCustomerProperties”处理的输入。
     */
    private void applyCustomerProperties(
        EnterpriseCustomerRecord enterprise,
        Element properties
    ) {
        if (properties == null) {
            return;
        }
        enterprise.setCustomerScale(text(properties, "CorpScale"));
        enterprise.setIndustryCode(text(properties, "IndCls"));
        enterprise.setAgricultureFlag(text(properties, "DrAcg"));
        enterprise.setGreenFlag(text(properties, "IsGr"));
        enterprise.setCustomerType(text(properties, "CorpTp"));
        enterprise.setTechnologyFlag(text(properties, "IsTech"));
    }

    /**
     * 更新授信评级相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param enterprise 企业对象，类型为 `EnterpriseCustomerRecord`，作为“applyCreditRating”处理的输入。
     * @param rating 评级对象，类型为 `Element`，作为“applyCreditRating”处理的输入。
     */
    private void applyCreditRating(
        EnterpriseCustomerRecord enterprise,
        Element rating
    ) {
        if (rating == null) {
            return;
        }
        enterprise.setCreditRating(text(rating, "CdtRatgs"));
        enterprise.setRatingSubject(text(rating, "RatgSub"));
        enterprise.setRatingDueDate(date(rating, "RatgDueDt"));
    }

    /**
     * 更新结算账户相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param account 账户对象，类型为 `EnterpriseSettlementAccountRecord`，作为“applySettlementAccount”处理的输入。
     * @param element element对象，类型为 `Element`，作为“applySettlementAccount”处理的输入。
     */
    private void applySettlementAccount(
        EnterpriseSettlementAccountRecord account,
        Element element
    ) {
        account.setAccountName(required(element, "AcctNm", "结算账户名称"));
        account.setAccountType(required(element, "AcctType", "结算账户类型"));
        LocalDate effectiveFrom = date(element, "AcctFctvDt");
        LocalDate effectiveTo = date(element, "AcctDueDt");
        if (effectiveFrom != null && effectiveTo != null && effectiveTo.isBefore(effectiveFrom)) {
            throw new BusinessValidationException(
                "SETTLEMENT_ACCOUNT_DATE_INVALID",
                "结算账户失效日期不能早于生效日期"
            );
        }
        account.setEffectiveFrom(effectiveFrom);
        account.setEffectiveTo(effectiveTo);
        Element agent = parser.firstChild(element, "AcctAgentInf");
        account.setAgentName(text(agent, "Name"));
        account.setAgentPhone(text(agent, "Phone"));
        String agentDocType = text(agent, "DocTp");
        String agentDocNo = text(agent, "CertiNum");
        requirePaired(agentDocType, agentDocNo, "账户联系人证件类型和证件号码");
        account.setAgentDocType(agentDocType);
        account.setAgentDocNo(agentDocNo);
        String backup = text(element, "AutoClsFlag");
        if (backup != null && !isSupplyChainChannel(account.getBusinessChannelCode())) {
            throw new BusinessValidationException(
                "AUTO_CLEARING_FLAG_NOT_ALLOWED",
                "备用清算路径标识仅供应链平台填写"
            );
        }
        account.setBackupClearingFlag("1".equals(backup) ? "1" : "0");
    }

    /**
     * 把输入转换或比较为至管理账户所需的规范形式，不产生额外业务写入。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param enterprise 企业对象，类型为 `EnterpriseCustomerRecord`，作为“toManagementAccount”处理的输入。
     * @param element element对象，类型为 `Element`，作为“toManagementAccount”处理的输入。
     * @param accountType 账户类型代码。
     * @param distributionType distribution类型代码。
     *
     * @return 返回读取、创建或更新后的 `ActiveManagementAccountRecord` 记录。
     */
    private ActiveManagementAccountRecord toManagementAccount(
        EnterpriseCustomerRecord enterprise,
        Element element,
        String accountType,
        String distributionType,
        String reportingUser,
        String reportingBranch
    ) {
        String channelCode = required(element, "AppBrId", "主动管理账户渠道");
        String accountNo = required(element, "Acct", "主动管理账号");
        if ("DT02".equals(distributionType)) {
            String openBranchId = required(element, "OpenBrId", "开户行机构参与者代码");
            boolean activeSettlement = false;
            String settlementBankId = null;
            for (EnterpriseSettlementAccountRecord account :
                subjectMapper.findSettlementAccounts()) {
                if (enterprise.getId().equals(account.getEnterpriseId())
                    && accountNo.equals(account.getAccountNo())
                    && "ACTIVE".equals(account.getAccountStatus())) {
                    activeSettlement = true;
                    settlementBankId = account.getOpenBankId();
                    break;
                }
            }
            if (!activeSettlement) {
                throw new BusinessValidationException(
                    "SETTLEMENT_ACCOUNT_NOT_FOUND",
                    "主动管理银行账户未在企业结算账户中报备"
                );
            }
            eligibilityService.validateSettlementAccount(accountNo, settlementBankId);
            BranchParticipantRecord branch =
                subjectMapper.findBranchByParticipantCode(openBranchId);
            if (branch == null || !isActiveBranchStatus(branch.getBranchStatus())) {
                throw new BusinessValidationException(
                    "OPEN_BRANCH_NOT_ACTIVE",
                    "开户行机构参与者不存在或已失效"
                );
            }
        } else {
            EnterpriseTicketAccountRecord ticket =
                subjectMapper.findTicketAccount(channelCode, accountNo);
            if (ticket == null || !"ACTIVE".equals(ticket.getAccountStatus())) {
                throw new BusinessValidationException(
                    "TICKET_ACCOUNT_NOT_FOUND",
                    "主动管理票据账户不存在或已失效"
                );
            }
        }
        ActiveManagementAccountRecord account = new ActiveManagementAccountRecord();
        account.setEnterpriseId(enterprise.getId());
        account.setBusinessChannelCode(channelCode);
        account.setAccountName(text(element, "AcctNm"));
        account.setAccountNo(accountNo);
        account.setOpenBankId(text(element, "OpenBrId"));
        account.setDistributionType(distributionType);
        account.setManagementAccountType(accountType);
        account.setAccountStatus("1");
        account.setReportingDate(businessDateProvider.currentDate());
        account.setReportingUser(
            reportingUser == null || reportingUser.trim().isEmpty()
                ? "SIMULATOR"
                : reportingUser.trim()
        );
        // 优先使用上行 PrpserInfo/PrpserBrId（9 位机构代码），缺省时按渠道解析有效 9 位机构代码，
        // 避免把 6 位渠道号写入 PAM.004.001 的 MaxMin9NumericText 节点导致下行 XSD 失败。
        String resolvedBranch = reportingBranch != null && reportingBranch.trim().matches("[0-9]{9}")
            ? reportingBranch.trim()
            : reportingBranchId(channelCode);
        account.setReportingBranchId(resolvedBranch);
        return account;
    }

    /**
     * 解析账户所属渠道对应的 9 位报送机构参与者代码。
     *
     * <p>实现要点：机构 A、机构 B 使用配置参与者代码；动态新接入渠道优先取该渠道下首个有效
     * 9 位机构参与者代码，无机构记录时回退 `000000000`，确保满足 PAM.004 `MaxMin9NumericText` 约束。
     *
     * @param channelCode 业务办理渠道代码。
     *
     * @return 9 位报送机构参与者代码。
     */
    private String reportingBranchId(String channelCode) {
        if (properties.getParticipantA().getChannelCode().equals(channelCode)) {
            return properties.getParticipantA().getParticipantCode();
        }
        if (properties.getParticipantB().getChannelCode().equals(channelCode)) {
            return properties.getParticipantB().getParticipantCode();
        }
        for (BranchParticipantRecord branch : subjectMapper.findBranches()) {
            if (channelCode.equals(branch.getBusinessChannelCode())
                && isActiveBranchStatus(branch.getBranchStatus())
                && branch.getParticipantCode() != null
                && branch.getParticipantCode().trim().matches("[0-9]{9}")) {
                return branch.getParticipantCode().trim();
            }
        }
        return "000000000";
    }

    /**
     * 校验`BackupClearingRule`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param enterprise 企业对象，类型为 `EnterpriseCustomerRecord`，作为“validateBackupClearingRule”处理的输入。
     */
    private void validateBackupClearingRule(EnterpriseCustomerRecord enterprise) {
        int count = subjectMapper.countActiveSettlementAccounts(enterprise.getId());
        if (count > 0) {
            int backups = subjectMapper.countActiveBackupClearingAccounts(enterprise.getId());
            if (backups > 1) {
                throw new BusinessValidationException(
                    "MULTIPLE_BACKUP_CLEARING_ACCOUNTS",
                    "企业在一个业务办理渠道只能有一个备用清算账户"
                );
            }
            if (isSupplyChainChannel(enterprise.getBusinessChannelCode()) && backups == 0) {
                throw new BusinessValidationException(
                    "BACKUP_CLEARING_ACCOUNT_REQUIRED",
                    "供应链平台企业必须报备一个备用清算路径账户"
                );
            }
        }
    }

    /**
     * 校验金融机构渠道下结算账户开户行与渠道属于同一法人。
     *
     * <p>实现要点：以渠道下机构参与者的 12 位支付系统行号作为法人归属代理；
     * 渠道没有机构主数据时不做拦截，避免内部虚拟渠道被误判。
     *
     * @param channelCode 业务办理渠道代码。
     * @param openBankId 结算账户开户行 12 位行号。
     */
    private List<Element> orderSettlementAccountOperations(
        EnterpriseCustomerRecord enterprise,
        List<Element> accounts
    ) {
        if (accounts == null || accounts.size() <= 1) {
            return accounts;
        }
        String firstOper = text(accounts.get(0), "AcctOperTp");
        if (!"OT03".equals(firstOper)) {
            return accounts;
        }
        List<Element> nonBackup = new ArrayList<Element>();
        List<Element> backup = new ArrayList<Element>();
        for (Element accountElement : accounts) {
            String accountNo = text(accountElement, "Acct");
            String openBankId = text(accountElement, "AcctSvcr");
            EnterpriseSettlementAccountRecord existing =
                accountNo != null && openBankId != null
                    ? subjectMapper.findSettlementAccount(accountNo, openBankId)
                    : null;
            if (existing != null && "1".equals(existing.getBackupClearingFlag())) {
                backup.add(accountElement);
            } else {
                nonBackup.add(accountElement);
            }
        }
        nonBackup.addAll(backup);
        return nonBackup;
    }

    private void requireSameLegalEntityAccount(String channelCode, String openBankId) {
        BusinessChannelRecord channel = subjectMapper.findChannel(channelCode);
        if (channel == null || !isFinancialChannel(channel.getChannelType())) {
            return;
        }
        boolean hasChannelBranchWithSystemBank = false;
        for (BranchParticipantRecord branch : subjectMapper.findBranches()) {
            if (channelCode.equals(branch.getBusinessChannelCode())
                && isActiveBranchStatus(branch.getBranchStatus())
                && branch.getSystemBankCode() != null
                && !branch.getSystemBankCode().trim().isEmpty()) {
                hasChannelBranchWithSystemBank = true;
                break;
            }
        }
        if (!hasChannelBranchWithSystemBank) {
            return;
        }
        if (subjectMapper.findBranchBySystemBankCode(channelCode, openBankId) == null) {
            throw new BusinessValidationException(
                "SETTLEMENT_BANK_LEGAL_ENTITY_MISMATCH",
                "结算账户开户行必须与业务办理渠道属于同一法人"
            );
        }
    }

    /**
     * 校验报文体中的业务办理渠道与传输头发送渠道一致。
     *
     * @param source 已持久化的原报文。
     * @param channelCode 报文体声明的业务办理渠道。
     */
    private void requireSenderChannel(MessageRecord source, String channelCode) {
        if (source == null
            || source.getSenderChannelCode() == null
            || source.getSenderChannelCode().trim().isEmpty()) {
            return;
        }
        if (!channelCode.equals(source.getSenderChannelCode())) {
            throw new BusinessValidationException(
                "CHANNEL_SENDER_MISMATCH",
                "报文体业务办理渠道与传输头发送渠道不一致"
            );
        }
    }

    /**
     * 校验报文只能在票交所营业阶段发起。
     *
     * <p>实现要点：MEM.006、MEM.008、MEM.011 的附录 1 发起时间窗口为 00（日间处理），
     * 仿真器以系统状态 `SS00` 表示营业阶段、`SS01` 表示日终阶段。
     *
     * @param messageCode 报文编号。
     */
    private void requireDaytimeProcessing(String messageCode) {
        if (!"SS00".equals(businessDateService.currentStatus())) {
            throw new BusinessValidationException(
                "MESSAGE_OUTSIDE_DAYTIME_WINDOW",
                messageCode + " 只能在票交所日间处理阶段发起"
            );
        }
    }

    /**
     * 校验业务办理渠道已参与有限追索服务。
     *
     * @param channelCode 业务办理渠道代码。
     */
    private void requireLimitedRecourseChannel(String channelCode) {
        if (!channelParticipatesLimitedRecourse(channelCode)) {
            throw new BusinessValidationException(
                "LIMITED_RECOURSE_CHANNEL_NOT_PARTICIPATING",
                "业务办理渠道未参与有限追索服务"
            );
        }
    }

    /**
     * 判断渠道是否已参与有限追索服务。
     *
     * @param channelCode 业务办理渠道代码。
     *
     * @return 参与时返回 true；渠道不存在或标记为拒绝时返回 false。
     */
    private boolean channelParticipatesLimitedRecourse(String channelCode) {
        BusinessChannelRecord channel = subjectMapper.findChannel(channelCode);
        return channel != null && !"0".equals(channel.getLimitedRecourseFlag());
    }

    /**
     * 校验 MEM.001 条件字段：平台才下发统一社会信用代码，银行/非银才下发大额支付行号，
     * 结算确认方式只在模式二下发。
     *
     * @param channelType 业务办理渠道类别。
     * @param socCode 统一社会信用代码。
     * @param clearingBankCode 大额支付系统行号。
     * @param clearingMode 清算模式。
     * @param settleConfirm 财务公司 ECDS 线上清算权限。
     */
    private void validateChannelConditionalFields(
        String channelType,
        String socCode,
        String clearingBankCode,
        String clearingMode,
        String settleConfirm
    ) {
        boolean platform = "MT05".equals(channelType) || "MT06".equals(channelType);
        boolean bank = "MT01".equals(channelType) || "MT02".equals(channelType);
        if (platform) {
            if (socCode == null) {
                throw new BusinessValidationException(
                    "CHANNEL_SOC_CODE_REQUIRED",
                    "供应链平台/B2B 平台必须下发统一社会信用代码"
                );
            }
            if (clearingMode != null) {
                throw new BusinessValidationException(
                    "CHANNEL_CLEARING_MODE_NOT_ALLOWED",
                    "供应链平台/B2B 平台不填写清算模式"
                );
            }
        } else if (socCode != null) {
            throw new BusinessValidationException(
                "CHANNEL_SOC_CODE_NOT_ALLOWED",
                "统一社会信用代码仅在供应链平台/B2B 平台下发"
            );
        }
        if (bank) {
            if (clearingBankCode == null) {
                throw new BusinessValidationException(
                    "CHANNEL_CLEARING_BANK_REQUIRED",
                    "银行/非银渠道必须下发大额支付系统行号"
                );
            }
            if (clearingMode == null) {
                throw new BusinessValidationException(
                    "CHANNEL_CLEARING_MODE_REQUIRED",
                    "银行/非银渠道必须下发清算模式"
                );
            }
        } else if (clearingBankCode != null) {
            throw new BusinessValidationException(
                "CHANNEL_CLEARING_BANK_NOT_ALLOWED",
                "大额支付系统行号仅在银行/非银渠道下发"
            );
        }
        if (settleConfirm != null && !"CLE002".equals(clearingMode)) {
            throw new BusinessValidationException(
                "CHANNEL_SETTLE_CONFIRM_NOT_ALLOWED",
                "财务公司 ECDS 线上清算权限仅在清算模式二下发"
            );
        }
        if ("CLE002".equals(clearingMode) && settleConfirm == null) {
            throw new BusinessValidationException(
                "CHANNEL_SETTLE_CONFIRM_REQUIRED",
                "清算模式为 CLE002 时必须填写财务公司 ECDS 线上清算权限"
            );
        }
    }

    /**
     * 按票据包号及子票区间精确查询当前待签收业务案例，防止拆票子票之间交叉授权。
     */
    private Map<String, Object> findPendingBusinessCaseForBill(BillRecord bill) {
        String subrange = null;
        if (bill.getRangeStartNo() != null && bill.getRangeEndNo() != null) {
            subrange = String.format("%012d,%012d", bill.getRangeStartNo(), bill.getRangeEndNo());
        }
        boolean allowWholePackage = bill.getParentBillId() == null;
        return subjectMapper.findLatestPendingBusinessCase(
            bill.getPackageNo(),
            subrange,
            allowWholePackage
        );
    }

    /**
     * 判断业务办理渠道是否处于有效状态（兼容 ACTIVE 与 ST01）。
     */
    private boolean isChannelActive(BusinessChannelRecord channel) {
        if (channel == null) {
            return false;
        }
        String status = channel.getChannelStatus();
        return "ACTIVE".equals(status) || "ST01".equals(status);
    }

    /**
     * 判断渠道类别是否允许发起 MEM.007.001（仅银行 MT01、非银 MT02、供应链平台 MT05）。
     */
    private boolean isMem007ChannelTypeAllowed(String channelType) {
        return "MT01".equals(channelType)
            || "MT02".equals(channelType)
            || "MT05".equals(channelType)
            || "BANK".equals(channelType)
            || "NON_BANK".equals(channelType)
            || "SUPPLY_CHAIN".equals(channelType);
    }

    /**
     * 校验 MEM.005 管理员三元组（ID/姓名/状态）必须同时填写或同时留空。
     */
    private void validateAdminTriple(String index, String id, String name, String status) {
        boolean hasId = id != null && !id.trim().isEmpty();
        boolean hasName = name != null && !name.trim().isEmpty();
        boolean hasStatus = status != null && !status.trim().isEmpty();
        if ((hasId || hasName || hasStatus) && !(hasId && hasName && hasStatus)) {
            throw new BusinessValidationException(
                "ADMIN_INFO_INCOMPLETE",
                "管理员 " + index + " 的用户 ID、姓名和状态必须同时填写或同时留空"
            );
        }
    }

    /**
     * 判断渠道是否为金融机构渠道。
     *
     * @param channelType 渠道类别代码。
     *
     * @return 银行、非银或对应 MT01/MT02 时返回 true。
     */
    private boolean isFinancialChannel(String channelType) {
        return "BANK".equals(channelType)
            || "NON_BANK".equals(channelType)
            || "MT01".equals(channelType)
            || "MT02".equals(channelType);
    }

    /**
     * 判断渠道是否为供应链平台或 B2B 平台。
     *
     * @param channelCode 业务办理渠道代码。
     *
     * @return 供应链平台、B2B 平台或对应 MT05/MT06 时返回 true。
     */
    private boolean isSupplyChainChannel(String channelCode) {
        BusinessChannelRecord channel = subjectMapper.findChannel(channelCode);
        if (channel == null) {
            return false;
        }
        String type = channel.getChannelType();
        return "MT05".equals(type) || "SUPPLY_CHAIN".equals(type);
    }

    /**
     * 确定账户集合的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param enterpriseId 企业业务标识。
     *
     * @return 返回企业结算账户记录结果列表；空集合表示查询成功但无匹配记录。
     */
    private List<EnterpriseSettlementAccountRecord> scopedAccounts(
        String channelCode,
        Long enterpriseId,
        String directParticipant,
        boolean supplyChain
    ) {
        BranchParticipantRecord queryingBranch = null;
        if (!supplyChain && directParticipant != null && !directParticipant.trim().isEmpty()) {
            queryingBranch = subjectMapper.findBranch(channelCode, directParticipant.trim());
        }
        boolean subBranchRestricted = queryingBranch != null
            && "CC01".equals(queryingBranch.getCorporateClass());
        String allowedSystemBankCode = subBranchRestricted
            ? queryingBranch.getSystemBankCode()
            : null;
        String allowedFallbackBankCode = subBranchRestricted
            && queryingBranch.getParticipantCode() != null
            && queryingBranch.getParticipantCode().matches("\\d{9}")
            ? "000" + queryingBranch.getParticipantCode()
            : null;
        List<EnterpriseSettlementAccountRecord> result =
            new ArrayList<EnterpriseSettlementAccountRecord>();
        for (EnterpriseSettlementAccountRecord account : subjectMapper.findSettlementAccounts()) {
            if (enterpriseId.equals(account.getEnterpriseId())
                && channelCode.equals(account.getBusinessChannelCode())
                && "ACTIVE".equals(account.getAccountStatus())) {
                if (subBranchRestricted) {
                    String openBankId = account.getOpenBankId();
                    boolean matchesSubBranch = openBankId != null
                        && (openBankId.equals(allowedSystemBankCode)
                            || openBankId.equals(allowedFallbackBankCode));
                    if (!matchesSubBranch) {
                        continue;
                    }
                }
                result.add(account);
            }
        }
        return result;
    }

    /**
     * 按票据包号及可选子票区间精确解析支付信用查询对应的票据主档。
     *
     * @param packageNo 30 位票据包号。
     * @param subrangeText 报文中可选的子票区间（起始,截止）。
     *
     * @return 命中的子票据或票据主档；未命中时返回 null。
     */
    private BillRecord resolveBillForCreditQuery(String packageNo, String subrangeText) {
        if (subrangeText != null && !subrangeText.trim().isEmpty()) {
            String[] parts = subrangeText.split(",");
            if (parts.length == 2) {
                try {
                    long start = Long.parseLong(parts[0].trim());
                    long end = Long.parseLong(parts[1].trim());
                    BillRecord exact = businessMapper.findBillByPackageNoAndRange(
                        packageNo,
                        start,
                        end
                    );
                    if (exact != null) {
                        return exact;
                    }
                } catch (NumberFormatException ignored) {
                    // 非数字区间交由后续 validateBillSubrange 统一抛出 CREDIT_QUERY_SUBRANGE_INVALID。
                }
            }
        }
        return businessMapper.findBillByPackageNo(packageNo);
    }

    /**
     * 补充被查询主体的多渠道企业信用评级与有效增信记录，用于 MEM.012.001 完整应答。
     *
     * @param subject 被查询主体。
     */
    private void enrichCreditQuerySubject(CreditQuerySubject subject) {
        if (subject == null) {
            return;
        }
        if (subject.getEnterprise() != null
            && subject.getEnterprise().getSocCode() != null) {
            List<EnterpriseCustomerRecord> ratings = new ArrayList<EnterpriseCustomerRecord>();
            for (EnterpriseCustomerRecord reported :
                subjectMapper.findEnterprisesBySoc(subject.getEnterprise().getSocCode())) {
                if ("ACTIVE".equals(reported.getCustomerStatus())
                    && reported.getCreditRating() != null
                    && !reported.getCreditRating().trim().isEmpty()) {
                    ratings.add(reported);
                }
            }
            subject.setRatingRecords(ratings);
        }
        List<Map<String, Object>> enhancements =
            subjectMapper.findCreditEnhancementsForSubject(subject.getParticipantIdentifier());
        if ((enhancements == null || enhancements.isEmpty())
            && subject.getEnterprise() != null
            && subject.getEnterprise().getSocCode() != null) {
            enhancements = subjectMapper.findCreditEnhancementsForSubject(
                subject.getEnterprise().getSocCode()
            );
        }
        subject.setCreditEnhancements(enhancements);
    }

    /**
     * 收集被查询主体及已生效承接原机构的全部承兑人识别代码，确保支付信用快照合并历史承接业务。
     *
     * @param subject 被查询主体。
     * @param businessDate 当前票交所业务日期。
     *
     * @return 去重后的主体识别代码列表。
     */
    private List<String> collectSnapshotIdentifiers(
        CreditQuerySubject subject,
        LocalDate businessDate
    ) {
        Set<String> identifiers = new LinkedHashSet<String>();
        identifiers.add(subject.getParticipantIdentifier());
        if (subject.getBranch() != null) {
            List<String> frontier = new ArrayList<String>();
            frontier.add(subject.getBranch().getParticipantCode());
            for (int depth = 0; depth < 10 && !frontier.isEmpty(); depth++) {
                List<String> nextFrontier = new ArrayList<String>();
                for (String currentCode : frontier) {
                    for (Map<String, Object> relation :
                        subjectMapper.findEffectiveBranchRelationsByCurrent(
                            currentCode,
                            businessDate
                        )) {
                        String original = mapText(relation, "original_participant_code");
                        if (original != null && !original.isEmpty() && identifiers.add(original)) {
                            nextFrontier.add(original);
                        }
                    }
                }
                frontier = nextFrontier;
            }
        }
        return new ArrayList<String>(identifiers);
    }

    /**
     * 判断票据是否处于未承兑或已作废/撤票状态。
     *
     * @param billStatus 票据当前状态。
     *
     * @return 未承兑或已失效时返回 true。
     */
    private boolean isUnacceptedBillStatus(String billStatus) {
        return billStatus == null
            || "已出票".equals(billStatus)
            || "已撤销".equals(billStatus)
            || "已撤票".equals(billStatus)
            || "已退票".equals(billStatus)
            || "已取消".equals(billStatus)
            || "已作废".equals(billStatus);
    }

    /**
     * 按统一社会信用代码查找企业在其他渠道已生效的有限追索签约记录（支持晚报备渠道直接发起 SS02）。
     *
     * @param socCode 企业统一社会信用代码。
     * @param itemCode 补充登记事项代码。
     *
     * @return 命中的有效签约记录；未签约时返回 null。
     */
    private EnterpriseSupplementRecord findActiveSignedSupplement(String socCode, String itemCode) {
        for (EnterpriseSupplementRecord item :
            subjectMapper.findSupplementsBySocAndItem(socCode, itemCode)) {
            if (item.getSignedChannelCode() != null
                && ("SIGNED".equals(item.getItemStatus())
                    || "CONFIRMED".equals(item.getItemStatus()))) {
                return item;
            }
        }
        return null;
    }

    /**
     * 为银行渠道转发 MEM.013.001 解析结算账户开户行对应的 9 位机构参与者代码。
     *
     * @param channelCode 目标银行渠道代码。
     * @param account 企业有效银行结算账户。
     *
     * @return 9 位开户行机构代码；无法解析时返回 null（调用方自动回退 DT01）。
     */
    private String resolveOpenBranchIdForAccount(
        String channelCode,
        EnterpriseSettlementAccountRecord account
    ) {
        if (account == null || account.getOpenBankId() == null) {
            return null;
        }
        String openBankId = account.getOpenBankId().trim();
        BranchParticipantRecord branch =
            subjectMapper.findBranchBySystemBankCode(channelCode, openBankId);
        if (branch != null
            && branch.getParticipantCode() != null
            && branch.getParticipantCode().matches("[0-9]{9}")) {
            return branch.getParticipantCode();
        }
        if (openBankId.matches("000[0-9]{9}")) {
            return openBankId.substring(3);
        }
        return null;
    }

    /**
     * 校验企业涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param socCode 社会统一信用代码。
     *
     * @return 返回读取、创建或更新后的 `EnterpriseCustomerRecord` 记录。
     */
    private EnterpriseCustomerRecord requireEnterprise(String channelCode, String socCode) {
        EnterpriseCustomerRecord enterprise = subjectMapper.findEnterpriseBySoc(
            channelCode,
            socCode
        );
        if (enterprise == null || !"ACTIVE".equals(enterprise.getCustomerStatus())) {
            throw new BusinessValidationException(
                "ENTERPRISE_NOT_ACTIVE",
                "企业未报备或状态无效：" + socCode
            );
        }
        return enterprise;
    }

    /**
     * 校验`SingleAccountOperation`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param accounts 待处理的acco集合。
     */
    private void requireSingleAccountOperation(List<Element> accounts) {
        Set<String> operations = new LinkedHashSet<String>();
        for (Element account : accounts) {
            String operation = required(account, "AcctOperTp", "账户操作类型");
            if ("OT04".equals(operation)) {
                throw new BusinessValidationException(
                    "SETTLEMENT_ACCOUNT_OPERATION_INVALID",
                    "企业账户维护不允许 OT04 补充操作"
                );
            }
            operations.add(operation);
        }
        if (operations.size() != 1) {
            throw new BusinessValidationException(
                "MIXED_ACCOUNT_OPERATIONS",
                "单个报文只允许一种结算账户操作类型"
            );
        }
    }

    /**
     * 确定分支机构的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：对输入做纯转换、比较或空值保护，不访问数据库，也不改变业务状态。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回读取、创建或更新后的 `BranchParticipantRecord` 记录。
     */
    private BranchParticipantRecord defaultBranch(String channelCode, String participantCode) {
        BranchParticipantRecord record = new BranchParticipantRecord();
        record.setBusinessChannelCode(channelCode);
        record.setParticipantCode(participantCode);
        return record;
    }

    /**
     * 校验`BranchForStorage`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    private void validateBranchForStorage(BranchParticipantRecord record) {
        if (record.getBranchType() == null
            || record.getBranchClass() == null
            || record.getFullNameZh() == null
            || record.getBranchStatus() == null) {
            throw new BusinessValidationException(
                "BRANCH_NOTIFICATION_INCOMPLETE",
                "机构参与者通知缺少类型、类别、名称或状态"
            );
        }
    }

    /**
     * 读取主数据事件类型和业务字段，形成可持久化的变更事件。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param messageCode CPES 报文编号。
     * @param entityType 实体类型代码。
     * @param entityKey 实体key字符串值，具体格式由对应协议字段约束。
     * @param eventType 票据状态事件类型。
     * @param before before对象，类型为 `Object`，作为“event”处理的输入。
     * @param after 之后对象，类型为 `Object`，作为“event”处理的输入。
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param resultMessage 结果报文字符串值，具体格式由对应协议字段约束。
     */
    private void event(
        MessageRecord source,
        String messageId,
        String messageCode,
        String entityType,
        String entityKey,
        String eventType,
        Object before,
        Object after,
        String resultCode,
        String resultMessage
    ) {
        BusinessEntityEventRecord event = new BusinessEntityEventRecord();
        event.setMessageInstanceId(source == null ? null : source.getId());
        event.setMessageId(messageId);
        event.setMessageCode(messageCode);
        event.setEntityType(entityType);
        event.setEntityKey(entityKey);
        event.setEventType(eventType);
        event.setBeforeSnapshot(json(before));
        event.setAfterSnapshot(json(after));
        event.setResultCode(resultCode);
        event.setResultMessage(resultMessage);
        subjectMapper.insertEvent(event);
    }

    /**
     * 构造承接关系变更快照，只保留页面需要展示的业务字段，避免把数据库列名直接暴露给前端。
     *
     * <p>实现要点：使用与领域记录一致的驼峰字段名，并统一生效日期的 `yyyy-MM-dd` 表示。
     *
     * @param relationType 承接关系变更类型。
     * @param originalParticipantCode 被承接机构参与者代码。
     * @param currentParticipantCode 承接机构参与者代码。
     * @param effectiveDate 承接关系生效日期。
     *
     * @return 返回可直接序列化为变更事件快照的字段映射。
     */
    private Map<String, Object> branchRelationSnapshot(
        String relationType,
        String originalParticipantCode,
        String currentParticipantCode,
        LocalDate effectiveDate,
        String relationStatus
    ) {
        Map<String, Object> snapshot = new LinkedHashMap<String, Object>();
        snapshot.put("relationType", relationType);
        snapshot.put("originalParticipantCode", originalParticipantCode);
        snapshot.put("currentParticipantCode", currentParticipantCode);
        snapshot.put("effectiveDate", effectiveDate);
        snapshot.put("relationStatus", relationStatus);
        return snapshot;
    }

    /**
     * 从 `sim_branch_relation` 查询结果中读取原生效日期，兼容数据库 DATE 和 TIMESTAMP 的文本表示。
     *
     * <p>实现要点：优先使用 `LocalDate`，其余值截取前 10 位后按 ISO 日期解析。
     *
     * @param source `findBranchRelation` 返回的数据库行映射。
     *
     * @return 返回承接关系原生效日期；字段为空时返回 `null`。
     */
    private LocalDate relationEffectiveDate(Map<String, Object> source) {
        Object value = mapValue(source, "effective_date");
        if (value == null) {
            return null;
        }
        if (value instanceof LocalDate) {
            return (LocalDate) value;
        }
        String text = String.valueOf(value);
        return LocalDate.parse(text.substring(0, 10));
    }

    /**
     * 按忽略下划线且不区分大小写的方式读取查询结果字段，兼容不同数据库驱动的列名风格。
     *
     * <p>实现要点：遍历映射键并以规范化名称匹配，未命中时返回 `null`。
     *
     * @param source 数据库查询结果映射。
     * @param key 目标字段名称。
     *
     * @return 返回匹配字段值；未命中时返回 `null`。
     */
    private String mapText(Map<String, Object> source, String key) {
        Object value = mapValue(source, key);
        return value == null ? null : String.valueOf(value);
    }

    private Object mapValue(Map<String, Object> source, String key) {
        if (source == null) {
            return null;
        }
        String normalizedKey = key.replace("_", "").toLowerCase();
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            if (entry.getKey().replace("_", "").toLowerCase().equals(normalizedKey)) {
                return entry.getValue();
            }
        }
        return null;
    }

    /**
     * 生成JSON的协议文本或调试快照，避免空值影响输出结构。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String json(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            return String.valueOf(value);
        }
    }

    private <T> T copy(T value, Class<T> type) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.readValue(
                objectMapper.writeValueAsBytes(value),
                type
            );
        } catch (Exception exception) {
            return value;
        }
    }

    /**
     * 生成快照值的协议文本或调试快照，避免空值影响输出结构。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param key key字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回按金融精度计算的金额。
     */
    private BigDecimal snapshotValue(Map<String, Object> source, String key) {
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
     * 确定首条的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param values 待处理的va集合。
     * @param label label字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回匹配的 DOM 元素；没有匹配节点时返回 `null`。
     */
    private Element first(List<Element> values, String label) {
        if (values.isEmpty()) {
            throw new BusinessValidationException("XML_ELEMENT_MISSING", "缺少" + label);
        }
        return values.get(0);
    }

    /**
     * 校验`d`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param parent 当前 XML 查找操作的父节点。
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     * @param label label字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    /**
     * 校验两个字段必须同时填写或同时为空。
     *
     * @param first 第一个字段值。
     * @param second 第二个字段值。
     * @param label 字段中文名称。
     */
    private void requirePaired(String first, String second, String label) {
        if ((first == null) != (second == null)) {
            throw new BusinessValidationException(
                "PAIRED_FIELD_INCOMPLETE",
                label + "必须同时填写或同时为空"
            );
        }
    }

    private String required(Element parent, String name, String label) {
        String value = text(parent, name);
        if (value == null || value.isEmpty()) {
            throw new BusinessValidationException(
                "XML_FIELD_MISSING",
                "缺少" + label + "（" + name + "）"
            );
        }
        return value;
    }

    /**
     * 校验`d`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param parent 当前 XML 查找操作的父节点。
     * @param first 首条字符串值，具体格式由对应协议字段约束。
     * @param second second字符串值，具体格式由对应协议字段约束。
     * @param label label字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String required(Element parent, String first, String second, String label) {
        String value = text(parent, first, second);
        if (value == null || value.isEmpty()) {
            throw new BusinessValidationException(
                "XML_FIELD_MISSING",
                "缺少" + label + "（" + first + "/" + second + "）"
            );
        }
        return value;
    }

    /**
     * 校验`dDate`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param parent 当前 XML 查找操作的父节点。
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     * @param label label字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回 `LocalDate` 类型的处理结果。
     */
    private LocalDate requiredDate(Element parent, String name, String label) {
        String value = required(parent, name, label);
        try {
            return LocalDate.parse(value);
        } catch (RuntimeException exception) {
            throw new BusinessValidationException("XML_DATE_INVALID", label + "格式错误");
        }
    }

    /**
     * 从 XML 节点读取并转换文本，缺失或格式错误时按调用契约返回空值或协议异常。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param parent 当前 XML 查找操作的父节点。
     * @param path 从父节点向目标字段逐级查找的 XML 标签路径。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String text(Element parent, String... path) {
        return parser.optionalText(parent, path);
    }

    /**
     * 从扩展属性集合中按属性名读取属性值。
     *
     * @param parent 包含 ExtInfs 的父节点。
     * @param name 扩展属性名。
     *
     * @return 返回属性值；没有时返回 null。
     */
    private String textOrExisting(
        Element parent,
        String name,
        String existingValue
    ) {
        String value = text(parent, name);
        return value == null ? existingValue : value;
    }

    /**
     * 从扩展属性集合中按属性名读取属性值。
     *
     * @param parent 包含 ExtInfs 的父节点。
     * @param name 扩展属性名。
     *
     * @return 返回属性值；没有时返回 null。
     */
    private String extensionValue(Element parent, String name) {
        Element extensions = parser.firstChild(parent, "ExtInfs");
        if (extensions == null) {
            return null;
        }
        String value = null;
        for (Element extension : parser.children(extensions, "ExtInf")) {
            String extensionName = text(extension, "Name");
            if (name.equalsIgnoreCase(extensionName)) {
                if (value != null) {
                    throw new BusinessValidationException(
                        "EXTENSION_DUPLICATE",
                        "扩展属性 " + name + " 只允许填写一组"
                    );
                }
                value = text(extension, "Value");
            }
        }
        return value;
    }

    /**
     * 校验邮箱格式并限制长度。
     *
     * @param value 邮箱地址。
     *
     * @return 返回原邮箱地址。
     */
    private String validateEmail(String value) {
        if (value.length() > 75 || containsChinese(value)) {
            throw new BusinessValidationException(
                "EMAIL_INVALID",
                "联系邮箱不能包含中文且长度不能超过 75"
            );
        }
        if (!value.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            throw new BusinessValidationException(
                "EMAIL_INVALID",
                "联系邮箱格式不正确"
            );
        }
        return value;
    }

    /**
     * 判断文本是否包含中文字符。
     *
     * @param value 待检查文本。
     *
     * @return 包含中文时返回 true。
     */
    private boolean containsChinese(String value) {
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (character >= '\u4e00' && character <= '\u9fa5') {
                return true;
            }
        }
        return false;
    }

    /**
     * 从 XML 节点读取并转换小数，缺失或格式错误时按调用契约返回空值或协议异常。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param parent 当前 XML 查找操作的父节点。
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回按金融精度计算的金额。
     */
    private BigDecimal decimal(Element parent, String name) {
        String value = text(parent, name);
        return value == null ? null : new BigDecimal(value);
    }

    /**
     * 从 XML 节点读取并转换日期，缺失或格式错误时按调用契约返回空值或协议异常。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param parent 当前 XML 查找操作的父节点。
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回 `LocalDate` 类型的处理结果。
     */
    private LocalDate date(Element parent, String name) {
        String value = text(parent, name);
        return value == null ? null : LocalDate.parse(value);
    }

    /**
     * 从 XML 节点读取并转换可选日期，缺失或格式错误时按调用契约返回空值或协议异常。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回 `LocalDate` 类型的处理结果。
     */
    private LocalDate optionalDate(String value) {
        return value == null || value.isEmpty() ? null : LocalDate.parse(value);
    }

    /**
     * 从 XML 节点读取并转换业务日期，缺失或格式错误时按调用契约返回空值或协议异常。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回 `LocalDate` 类型的处理结果。
     */
    private LocalDate businessDate(ParsedXmlMessage request) {
        Document document = parser.parse(request);
        String value = text(parser.firstChild(parser.mainBody(document), "BusiInf"), "Dt");
        return value == null ? businessDateProvider.currentDate() : LocalDate.parse(value);
    }

    /**
     * 确定状态的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String normalizeStatus(String value) {
        if (value == null) {
            return null;
        }
        return "ST01".equals(value) || "US01".equals(value) || "ACTIVE".equals(value)
            ? "ACTIVE"
            : "INACTIVE";
    }

    /**
     * 规范化交易员状态，精确保留 CPES 规范代码 US01/US02/US03/US04，兼容历史 ACTIVE/INACTIVE/CANCELED。
     *
     * @param value 报文或主数据中的交易员状态值。
     *
     * @return 返回 US01、US02、US03 或 US04。
     */
    private String normalizeTraderStatus(String value) {
        if (value == null) {
            return null;
        }
        if ("US01".equals(value) || "US02".equals(value)
            || "US03".equals(value) || "US04".equals(value)) {
            return value;
        }
        if ("ACTIVE".equals(value) || "ST01".equals(value)) {
            return "US01";
        }
        if ("CANCELED".equals(value) || "ST03".equals(value)) {
            return "US04";
        }
        return "US02";
    }

    /**
     * 把机构参与者通知中的 BrStatus 规范为规范代码集 ST01/ST02/ST03。
     *
     * <p>实现要点：兼容历史主数据中的 ACTIVE/INACTIVE/CANCELED，规范代码直接保留。
     *
     * @param value 待规范化的状态值。
     *
     * @return 返回 ST01、ST02 或 ST03。
     */
    private String normalizeBranchStatus(String value) {
        if (value == null) {
            return null;
        }
        if ("ST01".equals(value) || "ACTIVE".equals(value)) {
            return "ST01";
        }
        if ("ST02".equals(value) || "INACTIVE".equals(value)) {
            return "ST02";
        }
        if ("ST03".equals(value) || "CANCELED".equals(value)) {
            return "ST03";
        }
        return "ST02";
    }

    /**
     * 判断机构参与者状态是否为活动状态。
     *
     * <p>实现要点：规范代码 ST01 和历史代码 ACTIVE 都按活动处理，其余状态视为不可用。
     *
     * @param value 机构参与者状态。
     *
     * @return 活动状态返回 true。
     */
    private boolean isActiveBranchStatus(String value) {
        return "ST01".equals(value) || "ACTIVE".equals(value);
    }
}
