package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BranchTraderRecord;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.MasterDataNotificationData;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.OutboxRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.protocol.BusinessSubjectXmlWriter;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.SecureXmlMessageParser;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.XsdValidationService;
import com.finance.billsim.web.BusinessSubjectNotificationRequest;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 页面发起的 MEM001–MEM005 业务主体场务通知组装与广播/定向路由。
 *
 * <p><b>职责契约：</b>业务边界：本类校验页面字段、按方向 XSD 校验生成的下行 XML、
 * 同事务应用本机业务主体主数据并登记广播或定向 Outbox 下行任务；不直接执行 HTTP 发送。
 * <p><b>结构说明：</b>遵循《业务主体分册》和《概述分册》广播规范：
 * `MEM.001.002`、`MEM.002.002`、`MEM.004.002` 向全市场直连渠道广播（接收方固定 `999999`）；
 * `MEM.003.002` 向不含供应链/B2B 平台的直连渠道广播（接收方固定 `999999`）；
 * `MEM.005.002` 定向下发给机构参与者所属渠道，并支持同事务一键联动广播 `MEM.002.002`。
 * <p><b>关键不变量：</b>广播报文仅生成单条 `999999` 报文并按外部回调地址去重扇出 Outbox；
 * 本机主数据应用与 Outbox 登记处于同一事务，任一步失败整体回滚。
 */
@Service
public class BusinessSubjectNotificationService {
    private static final String MEM001 = "MEM.001.002";
    private static final String MEM002 = "MEM.002.002";
    private static final String MEM003 = "MEM.003.002";
    private static final String MEM004 = "MEM.004.002";
    private static final String MEM005 = "MEM.005.002";
    private static final String BROADCAST_CHANNEL_CODE = "999999";

    private static final String[] ALTRN_TYPES = {"AT01", "AT02"};
    private static final String[] CHANNEL_TYPES = {
        "MT01", "MT02", "MT03", "MT04", "MT05", "MT06"
    };
    private static final String[] CHANNEL_STATUSES = {"ST01", "ST02"};
    private static final String[] CLEARING_MODES = {"CLE001", "CLE002", "CLE003"};
    private static final String[] SETTLE_CONFIRMS = {"1", "2"};
    private static final String[] RELATION_TYPES = {"CC00", "CC01", "CC02"};
    private static final String[] BRANCH_TYPES = {
        "1", "2", "3", "4", "5", "6", "7", "8"
    };
    private static final String[] BRANCH_CLASSES = {
        "101",
        "201", "202", "203", "204", "205", "206", "207", "208",
        "301", "302", "303", "304", "305", "306", "307", "308", "309", "310", "311", "312",
        "401", "402", "403", "404", "405", "406", "407", "408", "409", "410", "411", "412", "413",
        "501", "502", "503", "504", "505", "506", "507", "508", "509", "510", "511",
        "601", "602", "603", "604", "605",
        "701", "702", "703", "704", "705", "706", "707", "708", "709",
        "801", "802", "803", "804", "805", "806", "807", "808", "809"
    };
    private static final String[] PROVINCE_CODES = {
        "11", "12", "13", "14", "15", "21", "22", "23",
        "31", "32", "33", "34", "35", "36", "37",
        "41", "42", "43", "44", "45", "46",
        "50", "51", "52", "53", "54",
        "61", "62", "63", "64", "65",
        "71", "81", "82"
    };
    private static final String[] CORPORATE_CLASSES = {"CC00", "CC01", "CC02"};
    private static final String[] BRANCH_STATUSES = {"ST01", "ST02", "ST03"};
    private static final String[] OPERATOR_TYPES = {"OT01", "OT02"};
    private static final String[] USER_TYPES = {"UT04"};
    private static final String[] USER_ROLES = {"UR01"};
    private static final String[] USER_STATUSES = {"US01", "US02", "US03", "US04"};
    private static final String[] YON_FLAGS = {"1", "0"};

    private final BusinessSubjectXmlWriter xmlWriter;
    private final BusinessSubjectMapper subjectMapper;
    private final BusinessSubjectMessageService subjectMessageService;
    private final SecureXmlMessageParser xmlParser;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final MessageIdService messageIdService;
    private final MessageRecorder messageRecorder;
    private final OutboxService outboxService;
    private final InboundMessageService inboundMessageService;
    private final SimulatorProperties properties;
    private final DownlinkEndpointPolicy endpointPolicy;
    private final XsdValidationService xsdValidationService;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造业务主体通知服务（测试兼容重载，未注入运行时路由策略与 XSD 校验服务时回退启动配置）。
     */
    public BusinessSubjectNotificationService(
        BusinessSubjectXmlWriter xmlWriter,
        BusinessSubjectMapper subjectMapper,
        BusinessSubjectMessageService subjectMessageService,
        SecureXmlMessageParser xmlParser,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        MessageIdService messageIdService,
        MessageRecorder messageRecorder,
        OutboxService outboxService,
        InboundMessageService inboundMessageService,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this(
            xmlWriter,
            subjectMapper,
            subjectMessageService,
            xmlParser,
            headerFactory,
            headerCodec,
            messageIdService,
            messageRecorder,
            outboxService,
            inboundMessageService,
            properties,
            null,
            null,
            businessDateProvider,
            clock
        );
    }

    /**
     * 构造业务主体通知服务并保存运行期协作者。
     *
     * @param xmlWriter XML 报文体生成组件，按 XSD 顺序构造字段。
     * @param subjectMapper 主体持久化接口，用于读取渠道、机构与交易员主数据。
     * @param subjectMessageService 业务主体报文处理器，用于复用主数据更新和事件留痕。
     * @param xmlParser 安全 XML 解析组件。
     * @param headerFactory 传输报文头工厂。
     * @param headerCodec 报文传输格式编解码器。
     * @param messageIdService 报文标识生成服务。
     * @param messageRecorder 报文留痕组件。
     * @param outboxService 待发送箱业务组件。
     * @param inboundMessageService 统一入站处理服务。
     * @param properties 仿真器运行配置。
     * @param endpointPolicy 运行时下行回调路由策略。
     * @param xsdValidationService 方向 XSD 校验服务。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟。
     */
    @Autowired
    public BusinessSubjectNotificationService(
        BusinessSubjectXmlWriter xmlWriter,
        BusinessSubjectMapper subjectMapper,
        BusinessSubjectMessageService subjectMessageService,
        SecureXmlMessageParser xmlParser,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        MessageIdService messageIdService,
        MessageRecorder messageRecorder,
        OutboxService outboxService,
        InboundMessageService inboundMessageService,
        SimulatorProperties properties,
        DownlinkEndpointPolicy endpointPolicy,
        XsdValidationService xsdValidationService,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this.xmlWriter = xmlWriter;
        this.subjectMapper = subjectMapper;
        this.subjectMessageService = subjectMessageService;
        this.xmlParser = xmlParser;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.messageIdService = messageIdService;
        this.messageRecorder = messageRecorder;
        this.outboxService = outboxService;
        this.inboundMessageService = inboundMessageService;
        this.properties = properties;
        this.endpointPolicy = endpointPolicy;
        this.xsdValidationService = xsdValidationService;
        this.businessDateProvider = businessDateProvider;
        this.clock = clock;
    }

    /**
     * 查询业务主体通知弹窗可选的已报备金融机构与平台渠道。
     *
     * <p>实现要点：从渠道主数据排除票交所和非活动渠道，按有效机构参与者数量过滤，
     * 并把内部遗留代码规范为 MEM001 可用的 MTxx/STxx 和 CLE00x 枚举。
     *
     * @return 返回按渠道代码排序的候选业务办理渠道列表。
     */
    public List<BusinessSubjectNotificationTarget> targets() {
        List<BusinessChannelRecord> channels = subjectMapper.findChannels();
        List<BranchParticipantRecord> branches = subjectMapper.findBranches();
        List<BusinessSubjectNotificationTarget> targets =
            new ArrayList<BusinessSubjectNotificationTarget>();
        for (BusinessChannelRecord channel : channels) {
            String channelCode = channel.getChannelCode();
            if (isBlank(channelCode)
                || channelCode.equals(properties.getExchangeChannelCode())
                || "EXCHANGE".equals(channel.getChannelType())
                || !isActiveStatus(channel.getChannelStatus())) {
                continue;
            }
            int participantCount = 0;
            for (BranchParticipantRecord branch : branches) {
                if (channelCode.equals(branch.getBusinessChannelCode())
                    && isActiveStatus(branch.getBranchStatus())) {
                    participantCount++;
                }
            }
            String normalizedType = normalizedMemberType(channel.getChannelType());
            BusinessSubjectNotificationTarget target =
                new BusinessSubjectNotificationTarget();
            target.setChannelCode(channelCode);
            target.setChannelName(channel.getChannelName());
            target.setChannelType(normalizedType);
            target.setChannelStatus(normalizedStatus(channel.getChannelStatus()));
            target.setSocCode(channel.getSocCode());
            target.setClearingBankCode(channel.getClearingBankCode());
            target.setClearingMode(normalizedClearMode(channel.getClearingMode()));
            target.setSettlementConfirmation(
                normalizedSettlementConfirmation(channel.getSettlementConfirmation())
            );
            target.setInternal(properties.isInternalSimulatedTarget(channelCode));
            target.setParticipantCount(participantCount);
            targets.add(target);
        }
        targets.sort(Comparator.comparing(BusinessSubjectNotificationTarget::getChannelCode));
        return targets;
    }

    /**
     * 按页面提交的字段组装、校验并发送一条业务主体通知（MEM001–MEM005）。
     *
     * <p>实现要点：`MEM001`/`MEM002`/`MEM004` 按全市场广播（`999999`）发送给所有直连渠道；
     * `MEM003` 按非平台直连渠道广播（`999999`）发送；`MEM005` 定向发往机构所属渠道，
     * 并在勾选 `alsoBroadcastMem002` 时同事务联动广播一条 `MEM.002.002`。
     *
     * @param request 页面提交的表单字段。
     *
     * @return 返回广播或定向处理结果，含去重扇出 Outbox 清单与可选联动报文信息。
     */
    @Transactional
    public BusinessSubjectNotificationResult send(BusinessSubjectNotificationRequest request) {
        String messageCode = resolveMessageCode(request.getMessageCode());
        if (MEM001.equals(messageCode)) {
            return sendChannelBroadcast(request);
        }
        if (MEM002.equals(messageCode)) {
            return sendBranchBroadcast(request);
        }
        if (MEM003.equals(messageCode)) {
            return sendTraderBroadcast(request);
        }
        if (MEM004.equals(messageCode)) {
            return sendRelationBroadcast(request);
        }
        return sendBranchUnicast(request);
    }

    /**
     * 发送全市场广播的 `MEM.001.002` 业务办理渠道信息通知。
     */
    private BusinessSubjectNotificationResult sendChannelBroadcast(
        BusinessSubjectNotificationRequest request
    ) {
        String subjectChannelCode = requireChannelCode(
            firstNonBlank(request.getChannelCode(), request.getTargetChannelCode()),
            "TARGET_CHANNEL_INVALID",
            "被变更业务办理渠道代码必须为 6 位数字"
        );
        if ("000000".equals(subjectChannelCode)
            || BROADCAST_CHANNEL_CODE.equals(subjectChannelCode)) {
            throw new BusinessValidationException(
                "CHANNEL_CODE_RESERVED",
                "票交所代码 000000 和广播代码 999999 不允许作为业务办理渠道维护"
            );
        }
        MasterDataNotificationData data = buildMem001Data(subjectChannelCode, request);
        LocalDateTime now = LocalDateTime.now(clock);
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.mem001(messageId, now, data);
        validateDownXml(MEM001, xml);
        List<String> extraExternal =
            !properties.isInternalSimulatedTarget(subjectChannelCode)
                && "ST01".equals(data.getChannelStatus())
                ? Collections.singletonList(subjectChannelCode)
                : Collections.<String>emptyList();
        return executeBroadcastNotification(
            MEM001,
            messageId,
            xml,
            false,
            extraExternal,
            true
        );
    }

    /**
     * 发送全市场广播的 `MEM.002.002` 机构参与者信息通知。
     */
    private BusinessSubjectNotificationResult sendBranchBroadcast(
        BusinessSubjectNotificationRequest request
    ) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime effectiveTime = parseDateTime(request.getEffectiveTime(), now);
        BranchParticipantRecord branch = buildBranchRecord(request, false);
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.mem002(messageId, now, effectiveTime, branch);
        validateDownXml(MEM002, xml);
        List<String> extraExternal =
            !properties.isInternalSimulatedTarget(branch.getBusinessChannelCode())
                ? Collections.singletonList(branch.getBusinessChannelCode())
                : Collections.<String>emptyList();
        return executeBroadcastNotification(
            MEM002,
            messageId,
            xml,
            false,
            extraExternal,
            true
        );
    }

    /**
     * 发送非平台直连渠道广播的 `MEM.003.002` 交易员信息通知。
     */
    private BusinessSubjectNotificationResult sendTraderBroadcast(
        BusinessSubjectNotificationRequest request
    ) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime effectiveTime = parseDateTime(request.getEffectiveTime(), now);
        String changeType = enumValue(
            request.getChangeType(),
            "AT02",
            "CHANGE_TYPE_INVALID",
            "MEM003 变更类型必须为 AT01 或 AT02",
            ALTRN_TYPES
        );
        BranchTraderRecord trader = buildTraderRecord(request, changeType);
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.mem003(messageId, now, changeType, effectiveTime, trader);
        validateDownXml(MEM003, xml);
        return executeBroadcastNotification(
            MEM003,
            messageId,
            xml,
            true,
            Collections.<String>emptyList(),
            true
        );
    }

    /**
     * 发送全市场广播的 `MEM.004.002` 机构参与者新原关系通知；
     * 若勾选 `alsoBroadcastMem002` 且承接关系已生效，同事务联动广播一条 `MEM.002.002`（`BrSts=ST03`）注销被承接机构。
     */
    private BusinessSubjectNotificationResult sendRelationBroadcast(
        BusinessSubjectNotificationRequest request
    ) {
        MasterDataNotificationData data = buildMem004Data(request);
        LocalDateTime now = LocalDateTime.now(clock);
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.mem004(messageId, now, data);
        validateDownXml(MEM004, xml);
        BusinessSubjectNotificationResult primary = executeBroadcastNotification(
            MEM004,
            messageId,
            xml,
            false,
            Collections.<String>emptyList(),
            true
        );

        boolean effectiveNow =
            ("CC00".equals(data.getChangeType()) || "CC01".equals(data.getChangeType()))
                && !data.getChangeDate().isAfter(businessDateProvider.currentDate());
        if (!Boolean.TRUE.equals(request.getAlsoBroadcastMem002()) || !effectiveNow) {
            return primary;
        }
        BranchParticipantRecord originalBranch = subjectMapper.findBranchByParticipantCode(
            data.getOriginalParticipantCode()
        );
        if (originalBranch == null
            || properties.getExchangeChannelCode().equals(originalBranch.getBusinessChannelCode())) {
            return primary;
        }
        BranchParticipantRecord canceledSnapshot = buildCanceledBranchSnapshot(originalBranch);
        String mem002Id = messageIdService.nextExchangeMessageId();
        LocalDateTime effectiveTime = businessDateProvider.currentDate().atTime(now.toLocalTime());
        String mem002Xml = xmlWriter.mem002(mem002Id, now, effectiveTime, canceledSnapshot);
        validateDownXml(MEM002, mem002Xml);
        BusinessSubjectNotificationResult companion = executeBroadcastNotification(
            MEM002,
            mem002Id,
            mem002Xml,
            false,
            Collections.<String>emptyList(),
            false
        );
        String summary = primary.getResultMessage()
            + "；已同步全市场广播 MEM.002.002 注销被承接机构 "
            + originalBranch.getParticipantCode()
            + "（BrSts=ST03，扇出 "
            + companion.getOutboxIds().size()
            + " 条下行任务）";
        return new BusinessSubjectNotificationResult(
            primary.getMessageCode(),
            primary.getMessageId(),
            primary.getMessageInstanceId(),
            primary.getDeliveryMode(),
            primary.getStatus(),
            primary.getTargetChannelCode(),
            primary.getOutboxId(),
            primary.getOutboxIds(),
            primary.getSendStatus(),
            summary,
            companion.getMessageCode(),
            companion.getMessageId(),
            companion.getMessageInstanceId(),
            companion.getOutboxIds()
        );
    }

    /**
     * 基于被承接机构的已有主数据构造符合 down/MEM.002.002.xsd 的注销（ST03）广播快照。
     */
    private BranchParticipantRecord buildCanceledBranchSnapshot(BranchParticipantRecord source) {
        String channelCode = source.getBusinessChannelCode();
        String participantCode = source.getParticipantCode();
        String branchType = source.getBranchType() != null && source.getBranchType().matches("[1-8]")
            ? source.getBranchType()
            : "2";
        String branchClass = source.getBranchClass() != null && source.getBranchClass().matches("[0-9]{3}")
            ? source.getBranchClass()
            : defaultBranchClass(branchType);
        String provinceCode = source.getProvinceCode() != null && source.getProvinceCode().matches("[0-9]{2}")
            ? source.getProvinceCode()
            : "31";
        String corporateClass = source.getCorporateClass() != null
            && source.getCorporateClass().matches("CC0[0-2]")
            ? source.getCorporateClass()
            : "CC00";
        String branchCode21 = source.getParticipantBusinessCode() != null
            && source.getParticipantBusinessCode().matches("[0-9]{21}")
            ? source.getParticipantBusinessCode()
            : generateBranchBusinessCode(
                corporateClass,
                branchType,
                channelCode,
                provinceCode,
                participantCode
            );
        String fullName = firstNonBlank(source.getFullNameZh(), source.getShortNameZh(), participantCode);
        String shortName = firstNonBlank(source.getShortNameZh(), fullName);

        BranchParticipantRecord snapshot = new BranchParticipantRecord();
        snapshot.setBusinessChannelCode(channelCode);
        snapshot.setParticipantCode(participantCode);
        snapshot.setParticipantBusinessCode(branchCode21);
        snapshot.setChangeType("AT02");
        snapshot.setBranchType(branchType);
        snapshot.setBranchClass(branchClass);
        snapshot.setFullNameZh(fullName);
        snapshot.setFullNameEn(emptyToNull(source.getFullNameEn()));
        snapshot.setShortNameZh(shortName);
        snapshot.setShortNameEn(emptyToNull(source.getShortNameEn()));
        snapshot.setSocCode(
            source.getSocCode() != null && source.getSocCode().matches("^[A-Za-z0-9-]{18}$")
                ? source.getSocCode()
                : null
        );
        snapshot.setProvinceCode(provinceCode);
        snapshot.setCorporateClass(corporateClass);
        snapshot.setProductBeginDate(source.getProductBeginDate());
        snapshot.setProductEndDate(source.getProductEndDate());
        snapshot.setBranchStatus("ST03");
        if ("5".equals(branchType)) {
            snapshot.setTransactionAccountStatus(null);
            snapshot.setCustodyAccountStatus(null);
        } else {
            snapshot.setTransactionAccountStatus("ST03");
            snapshot.setCustodyAccountStatus("ST03");
        }
        snapshot.setLegalRepresentative(firstNonBlank(source.getLegalRepresentative(), "法定代表人"));
        snapshot.setRegisteredCapital(source.getRegisteredCapital());
        snapshot.setAddress(firstNonBlank(source.getAddress(), "上海市浦东新区"));
        snapshot.setContactName(firstNonBlank(source.getContactName(), "场务联系人"));
        snapshot.setContactPhone(
            source.getContactPhone() != null && source.getContactPhone().matches("^[-0-9]{1,20}$")
                ? source.getContactPhone()
                : "021-88880000"
        );
        snapshot.setFax(
            source.getFax() != null && source.getFax().matches("^[-0-9]{1,20}$")
                ? source.getFax()
                : "021-88880001"
        );
        snapshot.setPostCode(
            source.getPostCode() != null && source.getPostCode().matches("^[0-9]{6}$")
                ? source.getPostCode()
                : "200120"
        );
        snapshot.setSystemBankCode(
            source.getSystemBankCode() != null && source.getSystemBankCode().matches("^[0-9]{12}$")
                ? source.getSystemBankCode()
                : null
        );
        snapshot.setEcdsAcctSvcr(
            source.getEcdsAcctSvcr() != null && source.getEcdsAcctSvcr().matches("^[0-9]{12}$")
                ? source.getEcdsAcctSvcr()
                : null
        );
        snapshot.setEcdsAcctId(
            source.getEcdsAcctId() != null && source.getEcdsAcctId().matches("^[A-Za-z0-9]{1,32}$")
                ? source.getEcdsAcctId()
                : null
        );
        snapshot.setNote(emptyToNull(source.getNote()));
        snapshot.setLeiCode(emptyToNull(source.getLeiCode()));
        return snapshot;
    }

    /**
     * 发送定向到机构所属渠道的 `MEM.005.002` 创建修改机构参与者通知，并可选联动广播 `MEM.002.002`。
     */
    private BusinessSubjectNotificationResult sendBranchUnicast(
        BusinessSubjectNotificationRequest request
    ) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime effectiveTime = parseDateTime(request.getEffectiveTime(), now);
        BranchParticipantRecord branch = buildBranchRecord(request, true);
        String targetChannel = branch.getBusinessChannelCode();
        boolean internal = properties.isInternalSimulatedTarget(targetChannel);
        if (!internal) {
            boolean hasEndpoint = endpointPolicy != null
                ? endpointPolicy.hasEndpointFor(targetChannel)
                : !isBlank(properties.getDownlinkEndpointUrl());
            if (!hasEndpoint) {
                throw new BusinessValidationException(
                    "DOWNLINK_ENDPOINT_NOT_CONFIGURED",
                    "机构所属渠道不是内部虚拟主体，且未配置外部票据系统下行回调地址"
                );
            }
        }
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.mem005(messageId, now, effectiveTime, branch);
        validateDownXml(MEM005, xml);
        TransportHeader header = headerFactory.outgoing(
            MEM005,
            messageId,
            properties.getExchangeChannelCode(),
            targetChannel,
            properties.getExchangeChannelCode(),
            targetChannel,
            "D"
        );
        MessageRecord generated = messageRecorder.recordGenerated(
            MEM005,
            xml,
            header,
            UUID.randomUUID().toString(),
            null,
            null,
            null,
            "EXCHANGE",
            internal ? "EX_TO_B" : logicalDirection(targetChannel),
            internal ? "COMPLETED" : "GENERATED"
        );
        ParsedXmlMessage parsed = xmlParser.parse(xml.getBytes(StandardCharsets.UTF_8));
        subjectMessageService.applyNotification(generated, parsed, MEM005);
        OutboxRecord outbox = internal ? null : outboxService.enqueueToA(generated, 1);

        String companionCode = null;
        String companionMsgId = null;
        Long companionInstanceId = null;
        List<Long> companionOutboxIds = Collections.emptyList();
        if (Boolean.TRUE.equals(request.getAlsoBroadcastMem002())) {
            BranchParticipantRecord persisted = subjectMapper.findBranch(
                branch.getBusinessChannelCode(),
                branch.getParticipantCode()
            );
            BranchParticipantRecord broadcastBranch = persisted == null ? branch : persisted;
            broadcastBranch.setChangeType(branch.getChangeType());
            String mem002Id = messageIdService.nextExchangeMessageId();
            String mem002Xml = xmlWriter.mem002(mem002Id, now, effectiveTime, broadcastBranch);
            validateDownXml(MEM002, mem002Xml);
            List<String> extraExternal = !internal
                ? Collections.singletonList(targetChannel)
                : Collections.<String>emptyList();
            BusinessSubjectNotificationResult companion = executeBroadcastNotification(
                MEM002,
                mem002Id,
                mem002Xml,
                false,
                extraExternal,
                false
            );
            companionCode = companion.getMessageCode();
            companionMsgId = companion.getMessageId();
            companionInstanceId = companion.getMessageInstanceId();
            companionOutboxIds = companion.getOutboxIds();
        }

        String baseSummary = internal
            ? "已定向应用本机主数据（MEM.005.002 → 内部渠道 " + targetChannel + "）"
            : "已同步主数据并登记定向下行任务（MEM.005.002 → 渠道 " + targetChannel + "）";
        String summary = companionCode == null
            ? baseSummary
            : baseSummary + "；已同步全市场广播 MEM.002.002（接收方 999999，扇出 "
                + companionOutboxIds.size() + " 条下行任务）";

        return new BusinessSubjectNotificationResult(
            MEM005,
            messageId,
            generated.getId(),
            internal ? "INTERNAL" : "DOWNLINK",
            internal ? "COMPLETED" : "GENERATED",
            targetChannel,
            outbox == null ? null : outbox.getId(),
            outbox == null
                ? Collections.<Long>emptyList()
                : Collections.singletonList(outbox.getId()),
            outbox == null ? "NOT_REQUIRED" : outbox.getSendStatus(),
            summary,
            companionCode,
            companionMsgId,
            companionInstanceId,
            companionOutboxIds
        );
    }

    /**
     * 执行广播类业务主体通知：生成单条 `999999` 报文、可选应用本机主数据，并按外部回调地址去重扇出 Outbox。
     *
     * @param messageCode 报文编号（MEM.001/002/003/004）。
     * @param messageId 已生成的报文标识号。
     * @param xml 已通过 XSD 校验的下行 XML。
     * @param excludePlatformChannels 为 true 时排除 MT05/MT06 平台渠道（MEM.003.002 专用）。
     * @param extraExternalChannels 额外纳入外部广播判断的渠道（如本次新增的外部渠道）。
     * @param applyLocalState 是否同事务调用主数据处理器落库；配套广播 MEM002 时为 false 避免重复写事件。
     *
     * @return 返回全市场广播处理结果。
     */
    private BusinessSubjectNotificationResult executeBroadcastNotification(
        String messageCode,
        String messageId,
        String xml,
        boolean excludePlatformChannels,
        List<String> extraExternalChannels,
        boolean applyLocalState
    ) {
        List<String> broadcastTargets = resolveBroadcastOutboxTargets(
            messageCode,
            excludePlatformChannels,
            extraExternalChannels
        );
        boolean hasExternalTarget = !broadcastTargets.isEmpty();
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            messageId,
            properties.getExchangeChannelCode(),
            BROADCAST_CHANNEL_CODE,
            properties.getExchangeChannelCode(),
            BROADCAST_CHANNEL_CODE,
            "D"
        );
        MessageRecord generated = messageRecorder.recordGenerated(
            messageCode,
            xml,
            header,
            UUID.randomUUID().toString(),
            null,
            null,
            null,
            "EXCHANGE",
            "EX_TO_ALL",
            hasExternalTarget ? "GENERATED" : "COMPLETED"
        );
        if (applyLocalState) {
            ParsedXmlMessage parsed = xmlParser.parse(xml.getBytes(StandardCharsets.UTF_8));
            subjectMessageService.applyNotification(generated, parsed, messageCode);
        }
        List<OutboxRecord> outboxes = enqueueBroadcastOutboxes(generated, broadcastTargets);
        List<Long> outboxIds = extractOutboxIds(outboxes);
        String scopeLabel = excludePlatformChannels ? "非平台直连渠道广播" : "全市场广播";
        String resultMessage;
        if (outboxes.isEmpty()) {
            resultMessage = "已按" + scopeLabel + "生成 " + messageCode
                + "（接收方 999999），已同步本机主数据，当前无外部直连下行目标";
        } else {
            resultMessage = "已按" + scopeLabel + "生成 " + messageCode
                + "（接收方 999999），已同步本机主数据并按去重后的外部回调地址扇出 "
                + outboxes.size() + " 条下行任务";
        }
        return new BusinessSubjectNotificationResult(
            messageCode,
            messageId,
            generated.getId(),
            "BROADCAST",
            hasExternalTarget ? "GENERATED" : "COMPLETED",
            BROADCAST_CHANNEL_CODE,
            outboxIds.isEmpty() ? null : outboxIds.get(0),
            outboxIds,
            outboxes.isEmpty() ? "NOT_REQUIRED" : outboxes.get(0).getSendStatus(),
            resultMessage,
            null,
            null,
            null,
            Collections.<Long>emptyList()
        );
    }

    /**
     * 解析广播报文（999999）需要扇出的外部下行目标清单（按最终回调地址去重），逻辑与 CCM014 保持一致。
     *
     * @param excludePlatformChannels 为 true 时排除供应链/B2B 平台渠道（MEM003 规范要求）。
     * @param extraExternalChannels 额外纳入的外部渠道代码。
     *
     * @return 按最终回调地址去重后的外部目标列表；全部为内部渠道时返回空列表。
     */
    private List<String> resolveBroadcastOutboxTargets(
        String messageCode,
        boolean excludePlatformChannels,
        List<String> extraExternalChannels
    ) {
        Set<String> externalChannels = new LinkedHashSet<String>();
        for (BusinessChannelRecord channel : subjectMapper.findChannels()) {
            String code = channel.getChannelCode();
            if (isBlank(code)
                || code.equals(properties.getExchangeChannelCode())
                || "EXCHANGE".equals(channel.getChannelType())
                || !isActiveStatus(channel.getChannelStatus())) {
                continue;
            }
            if (excludePlatformChannels && isPlatformType(normalizedMemberType(channel.getChannelType()))) {
                continue;
            }
            if (!properties.isInternalSimulatedTarget(code)) {
                externalChannels.add(code);
            }
        }
        if (extraExternalChannels != null) {
            for (String code : extraExternalChannels) {
                if (!isBlank(code)
                    && !code.equals(properties.getExchangeChannelCode())
                    && !properties.isInternalSimulatedTarget(code)) {
                    externalChannels.add(code);
                }
            }
        }
        if (externalChannels.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> sortedExternal = new ArrayList<String>(externalChannels);
        Collections.sort(sortedExternal);

        Map<String, String> urlToTarget = new LinkedHashMap<String, String>();
        boolean hasDefaultFallbackChannel = false;
        for (String channelCode : sortedExternal) {
            String overrideUrl = endpointPolicy == null
                ? ""
                : endpointPolicy.resolveBroadcastChannelEndpoint(channelCode, messageCode);
            if (overrideUrl != null && !overrideUrl.trim().isEmpty()) {
                String normalizedUrl = overrideUrl.trim();
                if (!urlToTarget.containsKey(normalizedUrl)) {
                    urlToTarget.put(normalizedUrl, channelCode);
                }
            } else {
                hasDefaultFallbackChannel = true;
            }
        }
        if (hasDefaultFallbackChannel) {
            String defaultUrl = endpointPolicy != null
                ? endpointPolicy.resolveBroadcastFallbackEndpoint(messageCode)
                : trim(properties.getDownlinkEndpointUrl());
            if (defaultUrl != null && !defaultUrl.trim().isEmpty()) {
                String normalizedDefault = defaultUrl.trim();
                if (!urlToTarget.containsKey(normalizedDefault)) {
                    urlToTarget.put(normalizedDefault, BROADCAST_CHANNEL_CODE);
                }
            }
        }
        if (urlToTarget.isEmpty()) {
            throw new BusinessValidationException(
                "DOWNLINK_ENDPOINT_NOT_CONFIGURED",
                "存在外部直连渠道，且未配置外部票据系统下行回调地址"
            );
        }
        return new ArrayList<String>(urlToTarget.values());
    }

    private List<OutboxRecord> enqueueBroadcastOutboxes(
        MessageRecord generated,
        List<String> broadcastTargets
    ) {
        List<OutboxRecord> outboxes = new ArrayList<OutboxRecord>();
        int sequence = 1;
        for (String target : broadcastTargets) {
            outboxes.add(outboxService.enqueueBroadcastTarget(generated, target, sequence++));
        }
        return outboxes;
    }

    private List<Long> extractOutboxIds(List<OutboxRecord> outboxes) {
        List<Long> ids = new ArrayList<Long>();
        for (OutboxRecord outbox : outboxes) {
            if (outbox != null && outbox.getId() != null) {
                ids.add(outbox.getId());
            }
        }
        return ids;
    }

    private void validateDownXml(String messageCode, String xml) {
        if (xsdValidationService != null) {
            xsdValidationService.validate(
                messageCode,
                "D",
                xml.getBytes(StandardCharsets.UTF_8)
            );
        }
    }

    /**
     * 校验并构造 MEM.001.002 渠道变更通知数据。
     */
    private MasterDataNotificationData buildMem001Data(
        String subjectChannelCode,
        BusinessSubjectNotificationRequest request
    ) {
        LocalDateTime now = LocalDateTime.now(clock);
        MasterDataNotificationData data = new MasterDataNotificationData();
        data.setMessageCode(MEM001);
        data.setTargetChannelCode(subjectChannelCode);
        data.setChangeType(enumValue(
            request.getChangeType(),
            "AT02",
            "CHANGE_TYPE_INVALID",
            "MEM001 变更类型必须为 AT01 或 AT02",
            ALTRN_TYPES
        ));
        BusinessChannelRecord existingChannel = subjectMapper.findChannel(subjectChannelCode);
        if ("AT01".equals(data.getChangeType()) && existingChannel != null) {
            throw new BusinessValidationException(
                "CHANNEL_ALREADY_EXISTS",
                "渠道已存在，AT01 新增不可重复创建，请改用 AT02 修改：" + subjectChannelCode
            );
        }
        if ("AT02".equals(data.getChangeType()) && existingChannel == null) {
            throw new BusinessValidationException(
                "CHANNEL_NOT_FOUND",
                "待修改的业务办理渠道不存在，请改用 AT01 新增：" + subjectChannelCode
            );
        }
        data.setChangeTime(parseDateTime(request.getEffectiveTime(), now));
        data.setChannelType(enumValue(
            request.getChannelType(),
            "MT01",
            "CHANNEL_TYPE_INVALID",
            "业务办理渠道类别必须为 MT01 至 MT06",
            CHANNEL_TYPES
        ));
        data.setChannelName(requireText(
            request.getChannelName(),
            "CHANNEL_NAME_REQUIRED",
            "业务办理渠道名称不能为空"
        ));
        data.setChannelStatus(enumValue(
            request.getChannelStatus(),
            "ST01",
            "CHANNEL_STATUS_INVALID",
            "业务办理渠道状态必须为 ST01 或 ST02",
            CHANNEL_STATUSES
        ));
        data.setSocCode(optionalPattern(
            request.getSocCode(),
            "^[A-Za-z0-9-]{18}$",
            "SOC_CODE_INVALID",
            "统一社会信用代码必须为 18 位字母、数字或短横线"
        ));
        data.setClearingBankCode(optionalPattern(
            request.getClearingBankCode(),
            "^[0-9]{12}$",
            "CLEARING_BANK_INVALID",
            "清算行号必须为 12 位数字"
        ));
        data.setClearingMode(optionalEnum(
            request.getClearingMode(),
            "CLEARING_MODE_INVALID",
            "清算模式必须为 CLE001、CLE002 或 CLE003",
            CLEARING_MODES
        ));
        data.setSettlementConfirmation(optionalEnum(
            request.getSettlementConfirmation(),
            "SETTLE_CONFIRM_INVALID",
            "结算确认方式必须为 1 或 2",
            SETTLE_CONFIRMS
        ));
        normalizeChannelConditionalFields(data);
        return data;
    }

    /**
     * 校验并构造 MEM.004.002 承接关系通知数据。
     */
    private MasterDataNotificationData buildMem004Data(
        BusinessSubjectNotificationRequest request
    ) {
        MasterDataNotificationData data = new MasterDataNotificationData();
        data.setMessageCode(MEM004);
        data.setTargetChannelCode(BROADCAST_CHANNEL_CODE);
        data.setChangeType(enumValue(
            request.getChangeType(),
            "CC00",
            "CHANGE_TYPE_INVALID",
            "MEM004 变更类型必须为 CC00、CC01 或 CC02",
            RELATION_TYPES
        ));
        data.setChangeDate(parseDate(
            request.getEffectiveDate(),
            businessDateProvider.currentDate()
        ));
        data.setOriginalParticipantCode(requireParticipantCode(
            request.getOriginalParticipantCode(),
            "ORIGINAL_PARTICIPANT_CODE_INVALID",
            "原机构参与者代码必须为 9 位数字"
        ));
        data.setCurrentParticipantCode(requireParticipantCode(
            request.getCurrentParticipantCode(),
            "CURRENT_PARTICIPANT_CODE_INVALID",
            "承接机构参与者代码必须为 9 位数字"
        ));
        if ("CC00".equals(data.getChangeType())
            && subjectMapper.findActiveBranchRelation(
                data.getOriginalParticipantCode(),
                data.getCurrentParticipantCode()
            ) != null) {
            throw new BusinessValidationException(
                "BRANCH_RELATION_ALREADY_EXISTS",
                "已存在相同的新原机构有效承接关系："
                    + data.getOriginalParticipantCode()
                    + " -> "
                    + data.getCurrentParticipantCode()
                    + "，如需修改生效日请改用 CC01"
            );
        }
        return data;
    }

    /**
     * 校验并构造 MEM.002.002 / MEM.005.002 机构参与者数据。
     *
     * <p>实现要点：修改已有机构时未填写的可选/联系字段自动继承已有主数据；
     * 21 位机构参与者编码留空时按规范自动拼接。
     */
    private BranchParticipantRecord buildBranchRecord(
        BusinessSubjectNotificationRequest request,
        boolean mem005Mode
    ) {
        String channelCode = requireChannelCode(
            firstNonBlank(request.getChannelCode(), request.getTargetChannelCode()),
            "TARGET_CHANNEL_INVALID",
            "机构所属业务办理渠道代码必须为 6 位数字"
        );
        if (channelCode.equals(properties.getExchangeChannelCode())) {
            throw new BusinessValidationException(
                "TARGET_CHANNEL_INVALID",
                "不能对票交所本体渠道 000000 发起机构参与者变更通知"
            );
        }
        BusinessChannelRecord channel = subjectMapper.findChannel(channelCode);
        if (channel == null) {
            throw new BusinessValidationException(
                "CHANNEL_NOT_FOUND",
                "所属业务办理渠道尚未登记：" + channelCode
            );
        }
        if (isPlatformType(normalizedMemberType(channel.getChannelType()))) {
            throw new BusinessValidationException(
                "PLATFORM_CHANNEL_BRANCH_NOT_ALLOWED",
                "供应链平台/B2B 平台渠道不设 9 位机构参与者，不能发起机构参与者通知"
            );
        }
        String participantCode = requireParticipantCode(
            request.getParticipantCode(),
            "PARTICIPANT_CODE_INVALID",
            "机构参与者代码必须为 9 位数字"
        );
        BranchParticipantRecord existing = subjectMapper.findBranch(channelCode, participantCode);
        String changeType = enumValue(
            request.getChangeType(),
            existing == null ? "AT01" : "AT02",
            "CHANGE_TYPE_INVALID",
            "机构参与者变更类型必须为 AT01 或 AT02",
            ALTRN_TYPES
        );
        if ("AT01".equals(changeType) && existing != null) {
            throw new BusinessValidationException(
                "BRANCH_ALREADY_EXISTS",
                "机构参与者已存在，AT01 新增不可重复创建，请改用 AT02 修改：" + participantCode
            );
        }
        if ("AT02".equals(changeType) && existing == null) {
            throw new BusinessValidationException(
                "BRANCH_NOT_FOUND",
                "待修改的机构参与者不存在，请改用 AT01 新增：" + participantCode
            );
        }
        String branchType = enumValue(
            firstNonBlank(request.getBranchType(), existing == null ? null : existing.getBranchType()),
            "2",
            "BRANCH_TYPE_INVALID",
            "机构参与者类别代码必须为 1 至 8",
            BRANCH_TYPES
        );
        String branchClass = enumValue(
            firstNonBlank(
                request.getBranchClass(),
                existing == null ? null : existing.getBranchClass()
            ),
            defaultBranchClass(branchType),
            "BRANCH_CLASS_INVALID",
            "机构参与者类型代码（BrClss）不在票交所合法枚举范围内",
            BRANCH_CLASSES
        );
        if (branchClass.charAt(0) != branchType.charAt(0)) {
            throw new BusinessValidationException(
                "BRANCH_CLASS_TYPE_MISMATCH",
                "机构参与者类型代码 " + branchClass + " 与机构类别 " + branchType + " 不匹配"
            );
        }
        String provinceCode = enumValue(
            firstNonBlank(
                request.getProvinceCode(),
                existing == null ? null : existing.getProvinceCode()
            ),
            "31",
            "PROVINCE_CODE_INVALID",
            "省份代码（PrCd）不在票交所 34 个合法省份枚举范围内",
            PROVINCE_CODES
        );
        String corporateClass = enumValue(
            firstNonBlank(
                request.getCorporateClass(),
                existing == null ? null : existing.getCorporateClass()
            ),
            "4".equals(branchType) || "7".equals(branchType) ? "CC02" : "CC00",
            "CORPORATE_CLASS_INVALID",
            "法人级别代码必须为 CC00、CC01 或 CC02",
            CORPORATE_CLASSES
        );
        if (("4".equals(branchType) || "7".equals(branchType)) && !"CC02".equals(corporateClass)) {
            throw new BusinessValidationException(
                "BRANCH_CORPORATE_CLASS_MISMATCH",
                "非法人产品类机构（BrTp=" + branchType + "）法人级别代码必须为 CC02"
            );
        }
        if (("5".equals(branchType) || "8".equals(branchType)) && !"CC00".equals(corporateClass)) {
            throw new BusinessValidationException(
                "BRANCH_CORPORATE_CLASS_MISMATCH",
                "虚拟系统参与者（BrTp=" + branchType + "）法人级别代码必须为 CC00"
            );
        }
        if (!"4".equals(branchType) && !"7".equals(branchType) && "CC02".equals(corporateClass)) {
            throw new BusinessValidationException(
                "BRANCH_CORPORATE_CLASS_MISMATCH",
                "非产品类机构（BrTp=" + branchType + "）法人级别代码不能为 CC02（非法人产品）"
            );
        }
        String fullNameZh = requireText(
            firstNonBlank(request.getFullNameZh(), existing == null ? null : existing.getFullNameZh()),
            "BRANCH_NAME_REQUIRED",
            "机构参与者中文全称不能为空"
        );
        String shortNameZh = requireText(
            firstNonBlank(
                request.getShortNameZh(),
                existing == null ? null : existing.getShortNameZh(),
                fullNameZh
            ),
            "BRANCH_SHORT_NAME_REQUIRED",
            "机构参与者中文简称不能为空"
        );
        String branchCode21 = optionalPattern(
            firstNonBlank(
                request.getParticipantBusinessCode(),
                existing == null ? null : existing.getParticipantBusinessCode()
            ),
            "^[0-9]{21}$",
            "BRANCH_BUSINESS_CODE_INVALID",
            "21 位机构参与者编码必须为 21 位数字"
        );
        if (branchCode21 == null) {
            branchCode21 = generateBranchBusinessCode(
                corporateClass,
                branchType,
                channelCode,
                provinceCode,
                participantCode
            );
        }
        String branchStatus = enumValue(
            firstNonBlank(
                request.getBranchStatus(),
                normalizeExistingBranchStatus(existing == null ? null : existing.getBranchStatus())
            ),
            "ST01",
            "BRANCH_STATUS_INVALID",
            "机构参与者状态必须为 ST01、ST02 或 ST03",
            BRANCH_STATUSES
        );
        boolean virtualAssetBranch = "5".equals(branchType);
        String txAcctStatus = optionalEnum(
            resolveOptionalField(
                request.getTransactionAccountStatus(),
                normalizeExistingBranchStatus(
                    existing == null ? null : existing.getTransactionAccountStatus()
                )
            ),
            "TX_ACCOUNT_STATUS_INVALID",
            "交易账户状态必须为 ST01、ST02 或 ST03",
            BRANCH_STATUSES
        );
        String regAcctStatus = optionalEnum(
            resolveOptionalField(
                request.getCustodyAccountStatus(),
                normalizeExistingBranchStatus(
                    existing == null ? null : existing.getCustodyAccountStatus()
                )
            ),
            "CUSTODY_ACCOUNT_STATUS_INVALID",
            "托管账户状态必须为 ST01、ST02 或 ST03",
            BRANCH_STATUSES
        );
        if (virtualAssetBranch) {
            txAcctStatus = null;
            regAcctStatus = null;
        } else {
            if (txAcctStatus == null && request.getTransactionAccountStatus() == null) {
                txAcctStatus = "ST03".equals(branchStatus) ? "ST03" : "ST01";
            }
            if (txAcctStatus == null) {
                throw new BusinessValidationException(
                    "TX_ACCOUNT_STATUS_REQUIRED",
                    "非虚拟资管机构参与者交易账户状态不能为空"
                );
            }
            if (regAcctStatus == null && request.getCustodyAccountStatus() == null) {
                regAcctStatus = "ST03".equals(branchStatus) ? "ST03" : "ST01";
            }
            if (regAcctStatus == null) {
                throw new BusinessValidationException(
                    "CUSTODY_ACCOUNT_STATUS_REQUIRED",
                    "非虚拟资管机构参与者托管账户状态不能为空"
                );
            }
            if ("ST03".equals(branchStatus)
                && ("ST01".equals(txAcctStatus) || "ST01".equals(regAcctStatus))) {
                throw new BusinessValidationException(
                    "CANCELED_BRANCH_ACCOUNT_ACTIVE",
                    "机构已注销（ST03）时，交易账户状态与托管账户状态不能为有效（ST01）"
                );
            }
        }

        BranchParticipantRecord record = new BranchParticipantRecord();
        record.setBusinessChannelCode(channelCode);
        record.setParticipantCode(participantCode);
        record.setParticipantBusinessCode(branchCode21);
        record.setChangeType(changeType);
        record.setBranchType(branchType);
        record.setBranchClass(branchClass);
        record.setFullNameZh(fullNameZh);
        record.setFullNameEn(resolveOptionalField(
            request.getFullNameEn(),
            existing == null ? null : existing.getFullNameEn()
        ));
        record.setShortNameZh(shortNameZh);
        record.setShortNameEn(resolveOptionalField(
            request.getShortNameEn(),
            existing == null ? null : existing.getShortNameEn()
        ));
        record.setSocCode(optionalPattern(
            resolveOptionalField(request.getSocCode(), existing == null ? null : existing.getSocCode()),
            "^[A-Za-z0-9-]{18}$",
            "SOC_CODE_INVALID",
            "统一社会信用代码必须为 18 位字母、数字或短横线"
        ));
        record.setProvinceCode(provinceCode);
        record.setCorporateClass(corporateClass);
        boolean productBranch = "4".equals(branchType)
            || "7".equals(branchType)
            || "CC02".equals(corporateClass);
        LocalDate productBeginDate = productBranch
            ? parseOptionalDate(
                request.getProductBeginDate(),
                existing != null ? existing.getProductBeginDate() : LocalDate.of(2020, 1, 1)
            )
            : null;
        LocalDate productEndDate = productBranch
            ? parseOptionalDate(
                request.getProductEndDate(),
                existing != null ? existing.getProductEndDate() : LocalDate.of(2099, 12, 31)
            )
            : null;
        if (productBeginDate != null && productEndDate != null && productEndDate.isBefore(productBeginDate)) {
            throw new BusinessValidationException(
                "PRODUCT_DATE_INVALID",
                "产品有效期止不能早于产品有效期起"
            );
        }
        record.setProductBeginDate(productBeginDate);
        record.setProductEndDate(productEndDate);
        record.setBranchStatus(branchStatus);
        record.setTransactionAccountStatus(txAcctStatus);
        record.setCustodyAccountStatus(regAcctStatus);
        record.setLegalRepresentative(requireText(
            firstNonBlank(
                request.getLegalRepresentative(),
                existing == null ? null : existing.getLegalRepresentative(),
                "法定代表人"
            ),
            "CORP_REP_REQUIRED",
            "法定代表人或负责人不能为空"
        ));
        record.setRegisteredCapital(parseOptionalDecimal(
            request.getRegisteredCapital(),
            existing == null ? null : existing.getRegisteredCapital()
        ));
        record.setAddress(requireText(
            firstNonBlank(
                request.getAddress(),
                existing == null ? null : existing.getAddress(),
                "上海市浦东新区"
            ),
            "ADDRESS_REQUIRED",
            "机构地址不能为空"
        ));
        record.setContactName(requireText(
            firstNonBlank(
                request.getContactName(),
                existing == null ? null : existing.getContactName(),
                "场务联系人"
            ),
            "CONTACT_NAME_REQUIRED",
            "联系人不能为空"
        ));
        record.setContactPhone(requirePattern(
            firstNonBlank(
                request.getContactPhone(),
                existing == null ? null : existing.getContactPhone(),
                "021-88880000"
            ),
            "^[-0-9]{1,20}$",
            "CONTACT_PHONE_INVALID",
            "联系电话只支持数字或短横线，最长 20 位"
        ));
        record.setFax(requirePattern(
            firstNonBlank(
                request.getFax(),
                existing == null ? null : existing.getFax(),
                "021-88880001"
            ),
            "^[-0-9]{1,20}$",
            "FAX_INVALID",
            "传真只支持数字或短横线，最长 20 位"
        ));
        record.setPostCode(requirePattern(
            firstNonBlank(
                request.getPostCode(),
                existing == null ? null : existing.getPostCode(),
                "200120"
            ),
            "^[0-9]{6}$",
            "POST_CODE_INVALID",
            "邮编必须为 6 位数字"
        ));
        String requestedBankCode = mem005Mode
            ? (request.getBranchAccountSvcr() != null ? request.getBranchAccountSvcr() : request.getSystemBankCode())
            : (request.getSystemBankCode() != null ? request.getSystemBankCode() : request.getBranchAccountSvcr());
        String fallbackBankCode = existing != null
            ? existing.getSystemBankCode()
            : channel.getClearingBankCode();
        String systemBankCode = optionalPattern(
            resolveOptionalField(requestedBankCode, fallbackBankCode),
            "^[0-9]{12}$",
            "SYSTEM_BANK_CODE_INVALID",
            "大额支付系统行号必须为 12 位数字"
        );
        record.setSystemBankCode(systemBankCode);
        record.setEcdsAcctSvcr(optionalPattern(
            resolveOptionalField(request.getEcdsAcctSvcr(), existing == null ? null : existing.getEcdsAcctSvcr()),
            "^[0-9]{12}$",
            "ECDS_ACCT_SVCR_INVALID",
            "电票代理行行号必须为 12 位数字"
        ));
        record.setEcdsAcctId(optionalPattern(
            resolveOptionalField(request.getEcdsAcctId(), existing == null ? null : existing.getEcdsAcctId()),
            "^[A-Za-z0-9]{1,32}$",
            "ECDS_ACCT_ID_INVALID",
            "电票代理账户账号必须为 1-32 位字母或数字"
        ));
        record.setNote(resolveOptionalField(
            request.getNote(),
            existing == null ? null : existing.getNote()
        ));
        record.setLeiCode(optionalPattern(
            resolveOptionalField(request.getLeiCode(), existing == null ? null : existing.getLeiCode()),
            "^[A-Za-z0-9]{20}$",
            "LEI_CODE_INVALID",
            "LEI 编码必须为 20 位字母或数字"
        ));

        if (mem005Mode) {
            record.setOperatorType(enumValue(
                request.getOperatorType(),
                "OT01",
                "OPERATOR_TYPE_INVALID",
                "MEM005 操作人类型必须为 OT01（场务）或 OT02（业务办理渠道）",
                OPERATOR_TYPES
            ));
            record.setBranchLevel(requirePattern(
                firstNonBlank(
                    request.getBranchLevel(),
                    existing == null ? null : existing.getBranchLevel(),
                    "1"
                ),
                "^[0-9]{1}$",
                "BRANCH_LEVEL_INVALID",
                "机构层级必须为 1 位数字"
            ));
            record.setBranchAccountSvcr(optionalPattern(
                resolveOptionalField(
                    request.getBranchAccountSvcr(),
                    existing != null ? existing.getBranchAccountSvcr() : systemBankCode
                ),
                "^[0-9]{12}$",
                "BRANCH_ACCOUNT_SVCR_INVALID",
                "机构参与者大额支付系统行号必须为 12 位数字"
            ));
            String branchAcctName = resolveOptionalField(
                request.getBranchAccountName(),
                existing == null ? null : existing.getBranchAccountName()
            );
            if (branchAcctName != null && branchAcctName.length() > 30) {
                throw new BusinessValidationException(
                    "BRANCH_ACCOUNT_NAME_TOO_LONG",
                    "机构内部账户名称（BrAcctNm）长度不能超过 30 字"
                );
            }
            record.setBranchAccountName(branchAcctName);
            record.setBranchAccountId(optionalPattern(
                resolveOptionalField(
                    request.getBranchAccountId(),
                    existing == null ? null : existing.getBranchAccountId()
                ),
                "^[A-Za-z0-9]{1,32}$",
                "BRANCH_ACCOUNT_ID_INVALID",
                "机构内部账户账号必须为 1-32 位字母或数字"
            ));
            record.setTransactionAccountId(virtualAssetBranch
                ? null
                : optionalPattern(
                    resolveOptionalField(
                        request.getTransactionAccountId(),
                        existing == null ? null : existing.getTransactionAccountId()
                    ),
                    "^[A-Za-z0-9]{1,32}$",
                    "TX_ACCOUNT_ID_INVALID",
                    "交易账号必须为 1-32 位字母或数字"
                ));
            record.setCustodyAccountId(virtualAssetBranch
                ? null
                : optionalPattern(
                    resolveOptionalField(
                        request.getCustodyAccountId(),
                        existing == null ? null : existing.getCustodyAccountId()
                    ),
                    "^[A-Za-z0-9]{1,32}$",
                    "CUSTODY_ACCOUNT_ID_INVALID",
                    "托管账号必须为 1-32 位字母或数字"
                ));
            record.setFundAccountNo(optionalPattern(
                resolveOptionalField(
                    request.getFundAccountNo(),
                    existing == null ? null : existing.getFundAccountNo()
                ),
                "^[A-Za-z0-9]{1,32}$",
                "FUND_ACCOUNT_NO_INVALID",
                "票交所资金账号必须为 1-32 位字母或数字"
            ));
            record.setNonBankAcctSvcr(optionalPattern(
                resolveOptionalField(
                    request.getNonBankAcctSvcr(),
                    existing == null ? null : existing.getNonBankAcctSvcr()
                ),
                "^[0-9]{12}$",
                "NON_BANK_ACCT_SVCR_INVALID",
                "出金账户开户行行号必须为 12 位数字"
            ));
            record.setNonBankWithdrawalAcctName(resolveOptionalField(
                request.getNonBankWithdrawalAcctName(),
                existing == null ? null : existing.getNonBankWithdrawalAcctName()
            ));
            record.setNonBankWithdrawalAcctId(optionalPattern(
                resolveOptionalField(
                    request.getNonBankWithdrawalAcctId(),
                    existing == null ? null : existing.getNonBankWithdrawalAcctId()
                ),
                "^[A-Za-z0-9]{1,32}$",
                "NON_BANK_ACCT_ID_INVALID",
                "出金账户账号必须为 1-32 位字母或数字"
            ));
            boolean hasNbSvcr = record.getNonBankAcctSvcr() != null;
            boolean hasNbName = record.getNonBankWithdrawalAcctName() != null;
            boolean hasNbId = record.getNonBankWithdrawalAcctId() != null;
            if ((hasNbSvcr || hasNbName || hasNbId) && !(hasNbSvcr && hasNbName && hasNbId)) {
                throw new BusinessValidationException(
                    "NON_BANK_ACCOUNT_INCOMPLETE",
                    "非银出金账户的行号、户名和账号必须同时填写或同时留空"
                );
            }
            record.setAdmin1Id(optionalPattern(
                resolveOptionalField(request.getAdmin1Id(), existing == null ? null : existing.getAdmin1Id()),
                "^[A-Za-z0-9]{1,10}$",
                "ADMIN_ID_INVALID",
                "管理员 1 用户 ID 必须为 1-10 位字母或数字"
            ));
            record.setAdmin1Name(resolveOptionalField(
                request.getAdmin1Name(),
                existing == null ? null : existing.getAdmin1Name()
            ));
            record.setAdmin1Status(optionalEnum(
                resolveOptionalField(
                    request.getAdmin1Status(),
                    normalizeExistingUserStatus(existing == null ? null : existing.getAdmin1Status())
                ),
                "ADMIN_STATUS_INVALID",
                "管理员 1 状态必须为 US01 至 US04",
                USER_STATUSES
            ));
            record.setAdmin2Id(optionalPattern(
                resolveOptionalField(request.getAdmin2Id(), existing == null ? null : existing.getAdmin2Id()),
                "^[A-Za-z0-9]{1,10}$",
                "ADMIN_ID_INVALID",
                "管理员 2 用户 ID 必须为 1-10 位字母或数字"
            ));
            record.setAdmin2Name(resolveOptionalField(
                request.getAdmin2Name(),
                existing == null ? null : existing.getAdmin2Name()
            ));
            record.setAdmin2Status(optionalEnum(
                resolveOptionalField(
                    request.getAdmin2Status(),
                    normalizeExistingUserStatus(existing == null ? null : existing.getAdmin2Status())
                ),
                "ADMIN_STATUS_INVALID",
                "管理员 2 状态必须为 US01 至 US04",
                USER_STATUSES
            ));
            validateAdminTriple("1", record.getAdmin1Id(), record.getAdmin1Name(), record.getAdmin1Status());
            validateAdminTriple("2", record.getAdmin2Id(), record.getAdmin2Name(), record.getAdmin2Status());
            if (record.getAdmin1Id() != null && record.getAdmin1Id().equals(record.getAdmin2Id())) {
                throw new BusinessValidationException(
                    "ADMIN_ID_DUPLICATE",
                    "管理员 1 与管理员 2 的用户 ID 不能相同"
                );
            }
        }
        return record;
    }

    /**
     * 校验并构造 MEM.003.002 交易员数据。
     */
    private BranchTraderRecord buildTraderRecord(
        BusinessSubjectNotificationRequest request,
        String changeType
    ) {
        String channelCode = requireChannelCode(
            firstNonBlank(request.getChannelCode(), request.getTargetChannelCode()),
            "TARGET_CHANNEL_INVALID",
            "交易员所属业务办理渠道代码必须为 6 位数字"
        );
        String participantCode = requireParticipantCode(
            request.getParticipantCode(),
            "PARTICIPANT_CODE_INVALID",
            "交易员所属机构参与者代码必须为 9 位数字"
        );
        BranchParticipantRecord branch = subjectMapper.findBranch(channelCode, participantCode);
        if (branch == null) {
            throw new BusinessValidationException(
                "BRANCH_NOT_FOUND",
                "交易员所属机构参与者未报备：" + channelCode + " / " + participantCode
            );
        }
        if ("ST03".equals(branch.getBranchStatus())) {
            throw new BusinessValidationException(
                "BRANCH_CANCELED",
                "已注销机构参与者不允许新增或修改交易员：" + participantCode
            );
        }
        String userId = requirePattern(
            request.getUserId(),
            "^[A-Za-z0-9]{1,10}$",
            "TRADER_USER_ID_INVALID",
            "交易员用户 ID 必须为 1-10 位字母或数字"
        );
        BranchTraderRecord existing = subjectMapper.findTrader(channelCode, participantCode, userId);
        if ("AT01".equals(changeType) && existing != null) {
            throw new BusinessValidationException(
                "TRADER_ALREADY_EXISTS",
                "交易员已存在，AT01 新增不可重复创建，请改用 AT02 修改：" + userId
            );
        }
        if ("AT02".equals(changeType) && existing == null) {
            throw new BusinessValidationException(
                "TRADER_NOT_FOUND",
                "待修改的交易员不存在，请改用 AT01 新增：" + userId
            );
        }

        BranchTraderRecord trader = new BranchTraderRecord();
        trader.setBusinessChannelCode(channelCode);
        trader.setParticipantCode(participantCode);
        trader.setUserId(userId);
        trader.setUserType(enumValue(
            firstNonBlank(request.getUserType(), existing == null ? null : existing.getUserType()),
            "UT04",
            "TRADER_USER_TYPE_INVALID",
            "MEM.003.002 仅同步机构参与者操作员交易员，用户类别必须为 UT04（机构操作员）",
            USER_TYPES
        ));
        trader.setUserRole(enumValue(
            firstNonBlank(request.getUserRole(), existing == null ? null : existing.getUserRole()),
            "UR01",
            "TRADER_USER_ROLE_INVALID",
            "MEM.003.002 仅同步交易员信息，用户身份必须为 UR01（交易员）",
            USER_ROLES
        ));
        trader.setUserName(requireText(
            firstNonBlank(request.getUserName(), existing == null ? null : existing.getUserName()),
            "TRADER_USER_NAME_REQUIRED",
            "交易员姓名不能为空"
        ));
        trader.setUserStatus(enumValue(
            firstNonBlank(
                request.getUserStatus(),
                normalizeExistingUserStatus(existing == null ? null : existing.getUserStatus())
            ),
            "US01",
            "TRADER_USER_STATUS_INVALID",
            "交易员状态必须为 US01、US02、US03 或 US04",
            USER_STATUSES
        ));
        trader.setAddress(resolveOptionalField(
            request.getAddress(),
            existing == null ? null : existing.getAddress()
        ));
        trader.setTelephone(optionalPattern(
            resolveOptionalField(request.getTelephone(), existing == null ? null : existing.getTelephone()),
            "^[-0-9]{1,20}$",
            "TRADER_TELEPHONE_INVALID",
            "联系电话只支持数字或短横线，最长 20 位"
        ));
        String mobilePublicFlag = optionalEnum(
            resolveOptionalField(
                request.getMobilePublicFlag(),
                existing == null ? null : existing.getMobilePublicFlag()
            ),
            "MOBILE_PUBLIC_FLAG_INVALID",
            "手机是否公开必须为 1（公开）或 0（不公开）",
            YON_FLAGS
        );
        String mobile = optionalPattern(
            resolveOptionalField(request.getMobile(), existing == null ? null : existing.getMobile()),
            "^[-0-9]{1,20}$",
            "TRADER_MOBILE_INVALID",
            "手机号码只支持数字或短横线，最长 20 位"
        );
        if (mobilePublicFlag != null && mobile == null) {
            throw new BusinessValidationException(
                "MOBILE_PUBLIC_FLAG_WITHOUT_MOBILE",
                "未填写手机号码（Cel）时，不允许设置手机是否公开标识（CelPubMk）"
            );
        }
        trader.setMobilePublicFlag(mobilePublicFlag);
        trader.setMobile(mobile);
        trader.setPersonalized(resolveOptionalField(
            request.getPersonalized(),
            existing == null ? null : existing.getPersonalized()
        ));
        String email = resolveOptionalField(
            request.getEmail(),
            existing == null ? null : existing.getEmail()
        );
        trader.setEmail(validateOptionalEmail(email));
        trader.setNote1(resolveOptionalField(
            request.getNote1(),
            existing == null ? null : existing.getNote1()
        ));
        trader.setNote2(resolveOptionalField(
            request.getNote2(),
            existing == null ? null : existing.getNote2()
        ));
        return trader;
    }

    /**
     * 按 MEM.001 条件字段规则严格校验渠道条件字段，禁止静默丢弃冲突要素。
     */
    private void normalizeChannelConditionalFields(MasterDataNotificationData data) {
        String type = data.getChannelType();
        boolean platform = isPlatformType(type);
        boolean bank = "MT01".equals(type) || "MT02".equals(type);
        if (platform) {
            if (data.getSocCode() == null) {
                throw new BusinessValidationException(
                    "CHANNEL_SOC_CODE_REQUIRED",
                    "供应链平台/B2B 平台必须填写统一社会信用代码"
                );
            }
            if (data.getClearingMode() != null) {
                throw new BusinessValidationException(
                    "CHANNEL_CLEARING_MODE_NOT_ALLOWED",
                    "供应链平台/B2B 平台不允许填写清算模式"
                );
            }
        } else if (data.getSocCode() != null) {
            throw new BusinessValidationException(
                "CHANNEL_SOC_CODE_NOT_ALLOWED",
                "统一社会信用代码仅在供应链平台/B2B 平台下发"
            );
        }
        if (bank) {
            if (data.getClearingBankCode() == null) {
                throw new BusinessValidationException(
                    "CHANNEL_CLEARING_BANK_REQUIRED",
                    "银行/非银渠道必须填写大额支付系统行号"
                );
            }
            if (data.getClearingMode() == null) {
                throw new BusinessValidationException(
                    "CHANNEL_CLEARING_MODE_REQUIRED",
                    "银行/非银渠道必须填写清算模式"
                );
            }
            if ("CLE003".equals(data.getClearingMode())) {
                throw new BusinessValidationException(
                    "CHANNEL_CLEARING_MODE_MISMATCH",
                    "银行/非银渠道不能使用资管类清算模式 CLE003"
                );
            }
        } else if (data.getClearingBankCode() != null) {
            throw new BusinessValidationException(
                "CHANNEL_CLEARING_BANK_NOT_ALLOWED",
                "大额支付系统行号仅在银行/非银渠道下发"
            );
        }
        if ("MT03".equals(type)
            && data.getClearingMode() != null
            && !"CLE003".equals(data.getClearingMode())) {
            throw new BusinessValidationException(
                "CHANNEL_CLEARING_MODE_MISMATCH",
                "资管类渠道（MT03）仅允许使用清算模式三（CLE003）"
            );
        }
        if (data.getSettlementConfirmation() != null && !"CLE002".equals(data.getClearingMode())) {
            throw new BusinessValidationException(
                "CHANNEL_SETTLE_CONFIRM_NOT_ALLOWED",
                "财务公司 ECDS 线上清算权限仅在清算模式二（CLE002）下发"
            );
        }
        if ("CLE002".equals(data.getClearingMode()) && data.getSettlementConfirmation() == null) {
            throw new BusinessValidationException(
                "CHANNEL_SETTLE_CONFIRM_REQUIRED",
                "清算模式为 CLE002 时必须填写财务公司 ECDS 线上清算权限"
            );
        }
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
     * 校验可选电子邮箱格式（长度不超过 75、不含中文且符合基本邮箱格式）。
     */
    private String validateOptionalEmail(String email) {
        if (email == null) {
            return null;
        }
        if (email.length() > 75 || email.matches(".*[\\u4e00-\\u9fa5].*")
            || !email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            throw new BusinessValidationException(
                "EMAIL_INVALID",
                "联系邮箱格式不正确或包含中文字符：" + email
            );
        }
        return email;
    }

    /**
     * 规范化页面提交的报文编号，支持 `MEM001`–`MEM005` 简写与完整编号。
     */
    private String resolveMessageCode(String value) {
        String code = trim(value);
        if ("MEM001".equalsIgnoreCase(code) || MEM001.equals(code)) {
            return MEM001;
        }
        if ("MEM002".equalsIgnoreCase(code) || MEM002.equals(code)) {
            return MEM002;
        }
        if ("MEM003".equalsIgnoreCase(code) || MEM003.equals(code)) {
            return MEM003;
        }
        if ("MEM004".equalsIgnoreCase(code) || MEM004.equals(code)) {
            return MEM004;
        }
        if ("MEM005".equalsIgnoreCase(code) || MEM005.equals(code)) {
            return MEM005;
        }
        throw new BusinessValidationException(
            "NOTIFICATION_MESSAGE_UNSUPPORTED",
            "只支持 MEM.001.002 至 MEM.005.002 业务主体通知"
        );
    }

    private String generateBranchBusinessCode(
        String corporateClass,
        String branchType,
        String channelCode,
        String provinceCode,
        String participantCode
    ) {
        String corpDigit = "CC01".equals(corporateClass)
            ? "2"
            : ("CC02".equals(corporateClass) ? "3" : "1");
        return corpDigit + branchType + channelCode + provinceCode + participantCode + "00";
    }

    private String requireChannelCode(String value, String code, String message) {
        String target = trim(value);
        if (!target.matches("[0-9]{6}")) {
            throw new BusinessValidationException(code, message);
        }
        return target;
    }

    private String requireText(String value, String code, String message) {
        String text = trim(value);
        if (text.isEmpty()) {
            throw new BusinessValidationException(code, message);
        }
        return text;
    }

    private String requirePattern(String value, String pattern, String code, String message) {
        String text = trim(value);
        if (!text.matches(pattern)) {
            throw new BusinessValidationException(code, message);
        }
        return text;
    }

    private String enumValue(
        String value,
        String defaultValue,
        String code,
        String message,
        String[] allowed
    ) {
        String text = trim(value);
        if (text.isEmpty()) {
            return defaultValue;
        }
        for (String candidate : allowed) {
            if (candidate.equals(text)) {
                return text;
            }
        }
        throw new BusinessValidationException(code, message);
    }

    private String optionalEnum(
        String value,
        String code,
        String message,
        String[] allowed
    ) {
        String text = trim(value);
        if (text.isEmpty()) {
            return null;
        }
        for (String candidate : allowed) {
            if (candidate.equals(text)) {
                return text;
            }
        }
        throw new BusinessValidationException(code, message);
    }

    private String optionalPattern(
        String value,
        String pattern,
        String code,
        String message
    ) {
        String text = trim(value);
        if (text.isEmpty()) {
            return null;
        }
        if (!text.matches(pattern)) {
            throw new BusinessValidationException(code, message);
        }
        return text;
    }

    private String requireParticipantCode(String value, String code, String message) {
        String text = trim(value);
        if (!text.matches("[0-9]{9}")) {
            throw new BusinessValidationException(code, message);
        }
        return text;
    }

    private LocalDateTime parseDateTime(String value, LocalDateTime defaultValue) {
        String text = trim(value);
        if (text.isEmpty()) {
            return defaultValue;
        }
        if (text.length() == 16 && text.charAt(10) == 'T') {
            text = text + ":00";
        }
        try {
            return LocalDateTime.parse(text);
        } catch (DateTimeParseException exception) {
            throw new BusinessValidationException(
                "EFFECTIVE_TIME_INVALID",
                "生效时间必须为 yyyy-MM-ddTHH:mm:ss 格式"
            );
        }
    }

    private LocalDate parseDate(String value, LocalDate defaultValue) {
        String text = trim(value);
        if (text.isEmpty()) {
            return defaultValue;
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException exception) {
            throw new BusinessValidationException(
                "EFFECTIVE_DATE_INVALID",
                "生效日期必须为 yyyy-MM-dd 格式"
            );
        }
    }

    private LocalDate parseOptionalDate(String value, LocalDate fallback) {
        if (value == null) {
            return fallback;
        }
        String text = value.trim();
        if (text.isEmpty()) {
            return null;
        }
        return parseDate(text, fallback);
    }

    private BigDecimal parseOptionalDecimal(String value, BigDecimal fallback) {
        if (value == null) {
            return fallback;
        }
        String text = value.trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            BigDecimal decimal = new BigDecimal(text);
            if (decimal.compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessValidationException(
                    "REGISTERED_CAPITAL_INVALID",
                    "注册资本不能为负数"
                );
            }
            BigDecimal stripped = decimal.stripTrailingZeros();
            int scale = Math.max(stripped.scale(), 0);
            int integerDigits = stripped.precision() - stripped.scale();
            if (scale > 2 || integerDigits > 13) {
                throw new BusinessValidationException(
                    "REGISTERED_CAPITAL_INVALID",
                    "注册资本整数位不能超过 13 位且小数位不能超过 2 位"
                );
            }
            return decimal;
        } catch (NumberFormatException exception) {
            throw new BusinessValidationException(
                "REGISTERED_CAPITAL_INVALID",
                "注册资本必须为数字（单位：亿元）"
            );
        }
    }

    private boolean isActiveStatus(String status) {
        return "ACTIVE".equals(status) || "ST01".equals(status);
    }

    private boolean isPlatformType(String normalizedMemberType) {
        return "MT05".equals(normalizedMemberType) || "MT06".equals(normalizedMemberType);
    }

    private String normalizedMemberType(String channelType) {
        if (channelType != null && channelType.matches("MT0[1-6]")) {
            return channelType;
        }
        if ("NON_BANK".equals(channelType)) {
            return "MT02";
        }
        if ("SUPPLY_CHAIN".equals(channelType)) {
            return "MT05";
        }
        if ("B2B".equals(channelType)) {
            return "MT06";
        }
        return "MT01";
    }

    /**
     * 解析可清空的可选字段：调用方未传字段（null）时继承旧值，显式传空串（""）时清空为 null。
     *
     * @param requested 请求传入的字段值。
     * @param existingValue 已有主数据中的字段值。
     *
     * @return 解析后的目标值（可为 null）。
     */
    private String resolveOptionalField(String requested, String existingValue) {
        if (requested == null) {
            return emptyToNull(existingValue);
        }
        return emptyToNull(requested);
    }

    /**
     * 按机构类别返回默认合法的 3 位机构类型代码。
     *
     * @param branchType 1-8 机构类别代码。
     *
     * @return 对应类别的默认 3 位机构类型代码。
     */
    private String defaultBranchClass(String branchType) {
        if ("1".equals(branchType)) {
            return "101";
        }
        if ("3".equals(branchType)) {
            return "301";
        }
        if ("4".equals(branchType)) {
            return "401";
        }
        if ("5".equals(branchType)) {
            return "501";
        }
        if ("6".equals(branchType)) {
            return "601";
        }
        if ("7".equals(branchType)) {
            return "701";
        }
        if ("8".equals(branchType)) {
            return "801";
        }
        return "202";
    }

    private String normalizedStatus(String status) {
        return isActiveStatus(status) ? "ST01" : "ST02";
    }

    private String normalizeExistingBranchStatus(String status) {
        if (status == null) {
            return null;
        }
        if ("ACTIVE".equals(status) || "PS01".equals(status)) {
            return "ST01";
        }
        if ("INACTIVE".equals(status) || "PS02".equals(status)) {
            return "ST02";
        }
        if ("CANCELED".equals(status) || "PS03".equals(status)) {
            return "ST03";
        }
        return status;
    }

    private String normalizeExistingUserStatus(String status) {
        if (status == null) {
            return null;
        }
        if ("ACTIVE".equals(status)) {
            return "US01";
        }
        if ("INACTIVE".equals(status)) {
            return "US02";
        }
        if ("CANCELED".equals(status)) {
            return "US04";
        }
        return status;
    }

    private String normalizedClearMode(String clearingMode) {
        if ("CLE001".equals(clearingMode)
            || "CLE002".equals(clearingMode)
            || "CLE003".equals(clearingMode)) {
            return clearingMode;
        }
        return null;
    }

    private String normalizedSettlementConfirmation(String settlementConfirmation) {
        return "1".equals(settlementConfirmation) || "2".equals(settlementConfirmation)
            ? settlementConfirmation
            : null;
    }

    private String logicalDirection(String targetChannel) {
        return properties.isParticipantAChannel(targetChannel)
            ? "EX_TO_A"
            : "EX_TO_EXT";
    }

    private String firstNonBlank(String... candidates) {
        if (candidates == null) {
            return null;
        }
        for (String candidate : candidates) {
            if (!isBlank(candidate)) {
                return candidate.trim();
            }
        }
        return null;
    }

    private String emptyToNull(String value) {
        String text = trim(value);
        return text.isEmpty() ? null : text;
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
