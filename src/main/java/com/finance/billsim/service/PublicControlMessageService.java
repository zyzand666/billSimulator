package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.ChannelOperatingStatusRecord;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.OutboxRecord;
import com.finance.billsim.domain.PublicControlBusinessDay;
import com.finance.billsim.domain.PublicControlDataChange;
import com.finance.billsim.domain.PublicControlExtensionInfo;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.PublicControlXmlWriter;
import com.finance.billsim.protocol.SecureXmlMessageParser;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.XmlDeclarations;
import com.finance.billsim.web.PublicControlBusinessDayRequest;
import com.finance.billsim.web.PublicControlCommonDataRequest;
import com.finance.billsim.web.PublicControlExtensionRequest;
import com.finance.billsim.web.PublicControlMessageRequest;
import java.io.IOException;
import java.io.Reader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Clob;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 公共控制 CCM.001.002 / CCM.002.002 / CCM.007.002 / CCM.013.002 / CCM.014.002 的页面发起、校验、组装和投递服务。
 *
 * <p><b>职责契约：</b>业务边界：本类把页面字段规范化为公共控制报文；CCM001/002/007/013 按目标渠道
 * 决定内部本机记录还是真实下行 Outbox，CCM013 还支持全市场广播，CCM014 由票交所向所有直连渠道广播；
 * CCM007 必须在同一事务内把目标渠道会话置为强制退出，CCM014 必须在同一事务内更新被通知
 * 渠道的运行状态（`FA00` 故障 / `FA01` 正常），CCM013 下行必须用票交所当前证书对报文体做
 * PKCS#7 签名。本类不直接执行 HTTP 发送，也不修改营业日、公共数据主表或渠道证书注册表。
 * <p><b>结构说明：</b>核心协作者包括 XML 组装器、报文留痕、报文号生成、传输头工厂、
 * 业务渠道主数据、下行 Outbox、渠道会话服务、渠道运行状态服务和运行配置；内部目标只留报文，
 * 外部目标额外登记下行任务，CCM014 使用接收方 `999999` 的单个全市场广播报文。
 * <p><b>关键不变量：</b>同一份报文只能选择一种投递模式；外部目标未配置回调地址时不得落库；
 * CCM014 不能指定单一目标渠道；CCM007 报文与渠道强制退出状态、CCM014 报文与渠道运行状态
 * 必须同事务提交；业务处理成功、报文生成成功和 HTTP 发送成功必须分别表述。
 */
@Service
public class PublicControlMessageService {
    private static final Logger log =
        LoggerFactory.getLogger(PublicControlMessageService.class);
    private static final String CCM001 = "CCM.001.002";
    private static final String CCM002 = "CCM.002.002";
    private static final String CCM004 = "CCM.004.002";
    private static final String CCM005 = "CCM.005.002";
    private static final String CCM006 = "CCM.006.002";
    private static final String CCM007 = "CCM.007.002";
    private static final String CCM008 = "CCM.008.002";
    private static final String CCM009 = "CCM.009.002";
    private static final String CCM010 = "CCM.010.002";
    private static final String CCM013 = "CCM.013.002";
    private static final String CCM014 = "CCM.014.002";
    private static final String BROADCAST_CHANNEL_CODE = "999999";
    private static final String EXCHANGE_PARTICIPANT_CODE = "000000000";
    private static final String BROADCAST_PARTICIPANT_CODE = "999999999";
    private static final String PLATFORM_PARTICIPANT = "0";
    private static final int MAX_ROWS = 100;
    private static final int MAX_NOTICE_CONTENT_LENGTH = 150;
    private static final int MAX_FREE_FORMAT_CONTENT_LENGTH = 1000;
    private static final int DOWNLINK_ATTACHMENT_MAX_LENGTH = 2097152;
    private static final int MAX_EXTENSION_VALUE_LENGTH = 2000;
    private static final List<String> PUBLIC_CONTROL_CODES = Collections.unmodifiableList(Arrays.asList(
        CCM001,
        CCM002,
        CCM005,
        CCM006,
        CCM007,
        CCM008,
        CCM009,
        CCM010,
        CCM013,
        CCM014
    ));
    private static final Set<String> ALLOWED_FREE_FORMAT_SUFFIXES =
        Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "jpg", "jpeg", "png", "gif", "bmp", "xls", "xlsx", "et",
            "doc", "docx", "wps", "ppt", "pps", "dps", "pdf", "zip", "rar"
        )));
    private static final String[] CHANGE_TYPES = {"CC00", "CC01", "CC02"};
    private static final String[] CERTIFICATE_CHANGE_TYPES = {"CC00", "CC02"};
    private static final String[] DELIVERY_SCOPES = {"SINGLE", "BROADCAST"};
    private static final String[] EFFECTIVE_TYPES = {"FT00", "FT01"};
    private static final String[] DATA_TYPES = {"CT00", "CT01", "CT02", "CT03", "CT04"};
    private static final String[] MEM_SYS_STATUSES = {"FA00", "FA01"};

    private final PublicControlXmlWriter xmlWriter;
    private final MessageMapper messageMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final MessageIdService messageIdService;
    private final MessageRecorder messageRecorder;
    private final OutboxService outboxService;
    private final TransportHeaderFactory headerFactory;
    private final SimulatorProperties properties;
    private final DownlinkEndpointPolicy endpointPolicy;
    private final BusinessDateProvider businessDateProvider;
    private final ChannelSessionService channelSessionService;
    private final ChannelOperatingStatusService operatingStatusService;
    private final Ccm013CertificateService certificateService;
    private final BusinessCalendarService businessCalendarService;
    private final PublicControlCommonDataCatalog commonDataCatalog;
    private final SecureXmlMessageParser xmlParser;
    private final Clock clock;

    /**
     * 构造公共控制消息服务（测试兼容重载，未注入运行时路由策略时回退读取启动配置）。
     */
    public PublicControlMessageService(
        PublicControlXmlWriter xmlWriter,
        MessageMapper messageMapper,
        BusinessSubjectMapper subjectMapper,
        MessageIdService messageIdService,
        MessageRecorder messageRecorder,
        OutboxService outboxService,
        TransportHeaderFactory headerFactory,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        ChannelSessionService channelSessionService,
        ChannelOperatingStatusService operatingStatusService,
        Ccm013CertificateService certificateService,
        BusinessCalendarService businessCalendarService,
        Clock clock
    ) {
        this(
            xmlWriter,
            messageMapper,
            subjectMapper,
            messageIdService,
            messageRecorder,
            outboxService,
            headerFactory,
            properties,
            null,
            businessDateProvider,
            channelSessionService,
            operatingStatusService,
            certificateService,
            businessCalendarService,
            null,
            null,
            clock
        );
    }

    /**
     * 构造公共控制消息服务（测试兼容重载，未注入公共数据目录与 XML 解析器）。
     */
    public PublicControlMessageService(
        PublicControlXmlWriter xmlWriter,
        MessageMapper messageMapper,
        BusinessSubjectMapper subjectMapper,
        MessageIdService messageIdService,
        MessageRecorder messageRecorder,
        OutboxService outboxService,
        TransportHeaderFactory headerFactory,
        SimulatorProperties properties,
        DownlinkEndpointPolicy endpointPolicy,
        BusinessDateProvider businessDateProvider,
        ChannelSessionService channelSessionService,
        ChannelOperatingStatusService operatingStatusService,
        Ccm013CertificateService certificateService,
        BusinessCalendarService businessCalendarService,
        Clock clock
    ) {
        this(
            xmlWriter,
            messageMapper,
            subjectMapper,
            messageIdService,
            messageRecorder,
            outboxService,
            headerFactory,
            properties,
            endpointPolicy,
            businessDateProvider,
            channelSessionService,
            operatingStatusService,
            certificateService,
            businessCalendarService,
            null,
            null,
            clock
        );
    }

    /**
     * 构造公共控制消息服务并保存运行期协作者。
     */
    @org.springframework.beans.factory.annotation.Autowired
    public PublicControlMessageService(
        PublicControlXmlWriter xmlWriter,
        MessageMapper messageMapper,
        BusinessSubjectMapper subjectMapper,
        MessageIdService messageIdService,
        MessageRecorder messageRecorder,
        OutboxService outboxService,
        TransportHeaderFactory headerFactory,
        SimulatorProperties properties,
        DownlinkEndpointPolicy endpointPolicy,
        BusinessDateProvider businessDateProvider,
        ChannelSessionService channelSessionService,
        ChannelOperatingStatusService operatingStatusService,
        Ccm013CertificateService certificateService,
        BusinessCalendarService businessCalendarService,
        PublicControlCommonDataCatalog commonDataCatalog,
        SecureXmlMessageParser xmlParser,
        Clock clock
    ) {
        this.xmlWriter = xmlWriter;
        this.messageMapper = messageMapper;
        this.subjectMapper = subjectMapper;
        this.messageIdService = messageIdService;
        this.messageRecorder = messageRecorder;
        this.outboxService = outboxService;
        this.headerFactory = headerFactory;
        this.properties = properties;
        this.endpointPolicy = endpointPolicy;
        this.businessDateProvider = businessDateProvider;
        this.channelSessionService = channelSessionService;
        this.operatingStatusService = operatingStatusService;
        this.certificateService = certificateService;
        this.businessCalendarService = businessCalendarService;
        this.commonDataCatalog = commonDataCatalog;
        this.xmlParser = xmlParser;
        this.clock = clock;
    }

    /**
     * 判断外部票据系统下行回调地址是否已配置（含运行时热配全局默认或任意渠道分流）。
     *
     * <p>实现要点：切日通知只向已配置回调地址的外部渠道下发，未配置时跳过外部渠道，
     * 避免把切日状态机绑定到外部联调环境。
     *
     * @return 已配置返回 true。
     */
    public boolean externalDownlinkConfigured() {
        return endpointPolicy != null
            ? endpointPolicy.hasAnyEndpointConfigured()
            : !isBlank(properties.getDownlinkEndpointUrl());
    }

    /**
     * 判断指定外部渠道当前是否存在生效的下行回调地址（渠道专属优先，其次全局默认）。
     *
     * @param targetChannel 目标 6 位渠道代码或广播代码。
     *
     * @return 存在可用回调地址时返回 true。
     */
    public boolean externalDownlinkConfigured(String targetChannel) {
        return endpointPolicy != null
            ? endpointPolicy.hasEndpointFor(targetChannel)
            : !isBlank(properties.getDownlinkEndpointUrl());
    }

    /**
     * 查询公共控制目标渠道和 CCM014 故障渠道候选。
     *
     * <p>实现要点：合并业务渠道主数据和配置中的机构 A、机构 B、静态对手渠道，
     * 排除票交所和停用渠道，按渠道代码去重后排序；内部标记直接复用运行配置判断；
     * 同时合并 CCM014 已登记的运行状态，供页面展示故障/正常标记；CCM014 广播也以该列表
     * 判断是否存在外部直连渠道。
     *
     * @return 返回按渠道代码排序的目标渠道列表。
     */
    public List<PublicControlTarget> targets() {
        Map<String, String> operatingStatuses =
            new HashMap<String, String>();
        for (ChannelOperatingStatusRecord status : operatingStatusService.findAll()) {
            operatingStatuses.put(status.getChannelCode(), status.getMemSysStatus());
        }
        Map<String, List<PublicControlBranchOption>> channelParticipants =
            channelParticipants();
        Map<String, PublicControlTarget> targets =
            new LinkedHashMap<String, PublicControlTarget>();
        for (BusinessChannelRecord channel : subjectMapper.findChannels()) {
            String channelCode = trim(channel.getChannelCode());
            if (isBlank(channelCode)
                || channelCode.equals(properties.getExchangeChannelCode())
                || "888888".equals(channelCode)
                || "EXCHANGE".equals(channel.getChannelType())
                || !isActiveStatus(channel.getChannelStatus())) {
                continue;
            }
            List<PublicControlBranchOption> participants =
                channelParticipants.getOrDefault(
                    channelCode,
                    Collections.<PublicControlBranchOption>emptyList()
                );
            addTarget(
                targets,
                channelCode,
                channel.getChannelName(),
                channel.getChannelType(),
                normalizedStatus(channel.getChannelStatus()),
                operatingStatuses.get(channelCode),
                participants.isEmpty() ? null : participants.get(0).getParticipantCode(),
                participants
            );
        }
        addConfiguredTarget(
            targets,
            properties.getParticipantA(),
            operatingStatuses,
            channelParticipants
        );
        addConfiguredTarget(
            targets,
            properties.getParticipantB(),
            operatingStatuses,
            channelParticipants
        );
        for (SimulatorProperties.Participant participant
            : properties.getCounterparties().values()) {
            addConfiguredTarget(
                targets,
                participant,
                operatingStatuses,
                channelParticipants
            );
        }
        List<PublicControlTarget> result =
            new ArrayList<PublicControlTarget>(targets.values());
        result.sort((left, right) ->
            left.getChannelCode().compareTo(right.getChannelCode()));
        return result;
    }

    /**
     * 汇总各渠道下全部有效的 9 位机构参与者候选项（供单渠道多机构参与者二级下拉选择）。
     *
     * <p>实现要点：优先纳入运行配置中的机构 A、机构 B 和静态对手，再合并业务主体主数据中
     * 该渠道下全部有效机构参与者并按参与者代码去重；首个元素与原 `participantCode` 口径一致。
     *
     * @return 返回渠道代码到机构参与者列表的映射。
     */
    private Map<String, List<PublicControlBranchOption>> channelParticipants() {
        Map<String, Map<String, PublicControlBranchOption>> grouped =
            new HashMap<String, Map<String, PublicControlBranchOption>>();
        if (properties.getParticipantA() != null) {
            putParticipantOption(grouped, properties.getParticipantA());
        }
        if (properties.getParticipantB() != null) {
            putParticipantOption(grouped, properties.getParticipantB());
        }
        if (properties.getCounterparties() != null) {
            for (SimulatorProperties.Participant participant
                : properties.getCounterparties().values()) {
                putParticipantOption(grouped, participant);
            }
        }
        for (BranchParticipantRecord branch : subjectMapper.findBranches()) {
            String channelCode = trim(branch.getBusinessChannelCode());
            String participantCode = trim(branch.getParticipantCode());
            if (!isBlank(channelCode)
                && !isBlank(participantCode)
                && isActiveStatus(branch.getBranchStatus())) {
                String name = !isBlank(branch.getShortNameZh())
                    ? branch.getShortNameZh().trim()
                    : (!isBlank(branch.getFullNameZh()) ? branch.getFullNameZh().trim() : participantCode);
                putParticipantOption(grouped, channelCode, participantCode, name);
            }
        }
        Map<String, List<PublicControlBranchOption>> result =
            new HashMap<String, List<PublicControlBranchOption>>();
        for (Map.Entry<String, Map<String, PublicControlBranchOption>> entry : grouped.entrySet()) {
            result.put(
                entry.getKey(),
                Collections.unmodifiableList(
                    new ArrayList<PublicControlBranchOption>(entry.getValue().values())
                )
            );
        }
        return result;
    }

    private void putParticipantOption(
        Map<String, Map<String, PublicControlBranchOption>> grouped,
        SimulatorProperties.Participant participant
    ) {
        String channelCode = trim(participant.getChannelCode());
        String participantCode = trim(participant.getParticipantCode());
        if (!isBlank(channelCode) && !isBlank(participantCode)) {
            String name = isBlank(participant.getName())
                ? participantCode
                : participant.getName().trim();
            putParticipantOption(grouped, channelCode, participantCode, name);
        }
    }

    private void putParticipantOption(
        Map<String, Map<String, PublicControlBranchOption>> grouped,
        String channelCode,
        String participantCode,
        String participantName
    ) {
        Map<String, PublicControlBranchOption> options = grouped.get(channelCode);
        if (options == null) {
            options = new LinkedHashMap<String, PublicControlBranchOption>();
            grouped.put(channelCode, options);
        }
        if (!options.containsKey(participantCode)) {
            options.put(
                participantCode,
                new PublicControlBranchOption(participantCode, participantName)
            );
        }
    }

    /**
     * 分页查询公共控制发送记录。
     *
     * <p>实现要点：读取 CCM.001.002、CCM.002.002、CCM.007.002、CCM.008.002、CCM.009.002、
     * CCM.010.002、CCM.013.002 和 CCM.014.002 八类公共控制报文；
     * 页码从 0 开始，页大小规范化为 10—100，按接收时间或创建时间倒序返回，保证页面分页稳定。
     *
     * @param page 页码，从 0 开始。
     * @param size 每页条数，最小 10、最大 100。
     *
     * @return 返回当前页记录、总条数、页码和实际页大小。
     */
    public PublicControlMessagePage pageMessages(int page, int size) {
        return pageMessages(page, size, null, null, null);
    }

    /**
     * 按报文类型、传输方向和关键字分页查询公共控制发送记录（全量服务端筛选）。
     *
     * @param page 页码，从 0 开始。
     * @param size 每页条数，最小 10、最大 100。
     * @param messageCode 可选报文类型筛选（如 CCM.008.002 或 CCM008）。
     * @param direction 可选传输方向筛选（U/D/B，B 表示 999999 广播）。
     * @param keyword 可选关键字（模糊匹配报文标识号、报文编号、收发渠道或状态）。
     *
     * @return 返回当前页记录、总条数、页码和实际页大小。
     */
    public PublicControlMessagePage pageMessages(
        int page,
        int size,
        String messageCode,
        String direction,
        String keyword
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(size, 10), 100);
        String codeText = trim(messageCode);
        String dirText = trim(direction).toUpperCase(Locale.ROOT);
        String normalizedDir = ("U".equals(dirText) || "D".equals(dirText) || "B".equals(dirText))
            ? dirText
            : null;
        String kwText = trim(keyword);
        String keywordPattern = kwText.isEmpty()
            ? null
            : "%" + kwText.toLowerCase(Locale.ROOT) + "%";
        List<String> codes;
        if (codeText.isEmpty() || "ALL".equalsIgnoreCase(codeText)) {
            codes = PUBLIC_CONTROL_CODES;
        } else {
            String normalizedCode = normalizeFilterMessageCode(codeText);
            if (normalizedCode == null) {
                return new PublicControlMessagePage(
                    new ArrayList<MessageRecord>(),
                    0L,
                    safePage,
                    safeSize
                );
            }
            codes = Collections.singletonList(normalizedCode);
        }
        boolean filtered = codes.size() != PUBLIC_CONTROL_CODES.size()
            || normalizedDir != null
            || keywordPattern != null;
        long total = filtered
            ? messageMapper.countByCodesFiltered(codes, normalizedDir, keywordPattern)
            : messageMapper.countByCodes(codes);
        List<MessageRecord> records = total == 0
            ? new ArrayList<MessageRecord>()
            : (filtered
                ? messageMapper.findPageByCodesFiltered(
                    codes,
                    normalizedDir,
                    keywordPattern,
                    safePage * safeSize,
                    safeSize
                )
                : messageMapper.findPageByCodes(codes, safePage * safeSize, safeSize));
        return new PublicControlMessagePage(records, total, safePage, safeSize);
    }

    private String normalizeFilterMessageCode(String value) {
        String upper = trim(value).toUpperCase(Locale.ROOT);
        for (String code : PUBLIC_CONTROL_CODES) {
            if (code.equals(upper)) {
                return code;
            }
            String shortCode = code.replace(".", "");
            if (shortCode.startsWith(upper) && upper.length() == 6) {
                return code;
            }
        }
        return null;
    }

    /**
     * 查询最近可查复的下行 CCM.009.002 业务查询报文（跨分页，供 CCM010 查复弹窗下拉选择与要素回显）。
     * 从原始 XML 中解析原查询方（Qryr）、查复方（Rspnr）、原查询日期（QryDt）、原查询书号（QryId）
     * 与原查询正文（Cnts），并标记是否已有成功受理的 CCM.010.002 查复报文。
     *
     * @param limit 最大返回条数，范围 10—100。
     *
     * @return 按最新时间倒序排列的下行 CCM009 摘要视图列表。
     */
    public List<PublicControlDownlinkQueryView> recentDownlinkQueries(int limit) {
        int safeLimit = Math.min(Math.max(limit, 10), 100);
        List<MessageRecord> candidates = messageMapper.findPageByCodesFiltered(
            Collections.singletonList(CCM009),
            "D",
            null,
            0,
            safeLimit
        );
        if (candidates == null || candidates.isEmpty()) {
            return Collections.emptyList();
        }
        List<MessageRecord> downlinkCandidates = new ArrayList<MessageRecord>(candidates.size());
        List<String> candidateMsgIds = new ArrayList<String>(candidates.size());
        List<Long> candidateInstanceIds = new ArrayList<Long>(candidates.size());
        for (MessageRecord record : candidates) {
            if (record != null && "D".equals(record.getDirection())) {
                downlinkCandidates.add(record);
                if (!isBlank(record.getMessageId())) {
                    candidateMsgIds.add(record.getMessageId());
                }
                if (record.getId() != null) {
                    candidateInstanceIds.add(record.getId());
                }
                if (downlinkCandidates.size() >= safeLimit) {
                    break;
                }
            }
        }
        if (downlinkCandidates.isEmpty()) {
            return Collections.emptyList();
        }
        Map<String, Long> repliedByOriginalMessageId = batchFindLatestReplies(candidateMsgIds);
        Map<Long, String> rawXmlById = batchFindRawXml(candidateInstanceIds);
        List<PublicControlDownlinkQueryView> result =
            new ArrayList<PublicControlDownlinkQueryView>(downlinkCandidates.size());
        for (MessageRecord record : downlinkCandidates) {
            result.add(toDownlinkQueryView(record, repliedByOriginalMessageId, rawXmlById.get(record.getId())));
        }
        return result;
    }

    /**
     * 按报文实例 ID 精确查询单条下行 CCM.009.002 的解析视图，支持对超过最近 50 条的历史查询发起查复。
     *
     * @param instanceId 下行 CCM.009.002 报文实例 ID。
     *
     * @return 解析后的下行查询摘要视图。
     */
    public PublicControlDownlinkQueryView findDownlinkQuery(Long instanceId) {
        if (instanceId == null) {
            throw new BusinessValidationException(
                "ORIGINAL_QUERY_NOT_FOUND",
                "原查询报文实例 ID 不能为空"
            );
        }
        MessageRecord record = messageMapper.findById(instanceId);
        if (record == null
            || !CCM009.equals(record.getMessageCode())
            || !"D".equals(record.getDirection())) {
            throw new BusinessValidationException(
                "ORIGINAL_QUERY_NOT_FOUND",
                "未找到可查复的下行 CCM.009.002 报文实例：" + instanceId
            );
        }
        Map<String, Long> replied = isBlank(record.getMessageId())
            ? Collections.<String, Long>emptyMap()
            : batchFindLatestReplies(Collections.singletonList(record.getMessageId()));
        Map<Long, String> xmlMap = batchFindRawXml(Collections.singletonList(record.getId()));
        return toDownlinkQueryView(record, replied, xmlMap.get(record.getId()));
    }

    private Map<String, Long> batchFindLatestReplies(List<String> originalMessageIds) {
        Map<String, Long> out = new HashMap<String, Long>();
        if (originalMessageIds == null || originalMessageIds.isEmpty()) {
            return out;
        }
        List<Map<String, Object>> rows = messageMapper.findLatestRepliesByOriginalMessageIds(
            CCM010,
            "U",
            "COMPLETED",
            originalMessageIds
        );
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                if (row == null) {
                    continue;
                }
                Object rawOrig = row.containsKey("original_message_id")
                    ? row.get("original_message_id")
                    : row.get("ORIGINAL_MESSAGE_ID");
                Object rawReply = row.containsKey("reply_id")
                    ? row.get("reply_id")
                    : row.get("REPLY_ID");
                if (rawOrig != null && rawReply instanceof Number) {
                    out.put(String.valueOf(rawOrig), ((Number) rawReply).longValue());
                }
            }
        }
        return out;
    }

    private Map<Long, String> batchFindRawXml(List<Long> instanceIds) {
        Map<Long, String> out = new HashMap<Long, String>();
        if (xmlParser == null || instanceIds == null || instanceIds.isEmpty()) {
            return out;
        }
        List<Map<String, Object>> rows = messageMapper.findRawXmlByMessageIds(instanceIds);
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                if (row == null) {
                    continue;
                }
                Object rawId = row.containsKey("message_instance_id")
                    ? row.get("message_instance_id")
                    : row.get("MESSAGE_INSTANCE_ID");
                Object rawXml = row.containsKey("raw_xml")
                    ? row.get("raw_xml")
                    : row.get("RAW_XML");
                String xmlText = extractXmlText(rawXml);
                if (rawId instanceof Number && xmlText != null) {
                    out.put(((Number) rawId).longValue(), xmlText);
                }
            }
        }
        return out;
    }

    private String extractXmlText(Object rawXml) {
        if (rawXml == null) {
            return null;
        }
        if (rawXml instanceof String) {
            return (String) rawXml;
        }
        if (rawXml instanceof Clob) {
            Clob clob = (Clob) rawXml;
            try (Reader reader = clob.getCharacterStream()) {
                if (reader == null) {
                    return null;
                }
                StringBuilder sb = new StringBuilder();
                char[] buf = new char[4096];
                int read;
                while ((read = reader.read(buf)) != -1) {
                    sb.append(buf, 0, read);
                }
                return sb.toString();
            } catch (SQLException | IOException ex) {
                log.warn("读取 sim_message_payload.raw_xml CLOB 失败: {}", ex.getMessage());
                return null;
            }
        }
        return String.valueOf(rawXml);
    }

    private PublicControlDownlinkQueryView toDownlinkQueryView(
        MessageRecord record,
        Map<String, Long> repliedByOriginalMessageId,
        String rawXml
    ) {
        PublicControlDownlinkQueryView view = new PublicControlDownlinkQueryView();
        view.setId(record.getId());
        view.setMessageId(record.getMessageId());
        view.setMessageCreatedAt(record.getMessageCreatedAt());
        view.setSenderChannelCode(record.getSenderChannelCode());
        view.setSenderParticipantCode(record.getSenderParticipantCode());
        view.setReceiverChannelCode(record.getReceiverChannelCode());
        view.setReceiverParticipantCode(record.getReceiverParticipantCode());
        view.setCreatedAt(record.getCreatedAt());
        Long replyId = repliedByOriginalMessageId.get(record.getMessageId());
        view.setReplied(replyId != null);
        view.setReplyMessageInstanceId(replyId);
        if (xmlParser == null || isBlank(rawXml)) {
            return view;
        }
        try {
            String normalizedXml = XmlDeclarations.ensureDeclaration(rawXml.trim());
            ParsedXmlMessage parsed = xmlParser.parse(
                normalizedXml.getBytes(StandardCharsets.UTF_8)
            );
            if (!isBlank(parsed.getQueryResponderChannelCode())) {
                view.setReceiverChannelCode(
                    parsed.getQueryResponderChannelCode().trim()
                );
            }
            if (!isBlank(parsed.getQueryResponderParticipantCode())) {
                view.setReceiverParticipantCode(
                    parsed.getQueryResponderParticipantCode().trim()
                );
            }
            if (!isBlank(parsed.getQueryInitiatorChannelCode())) {
                view.setSenderChannelCode(
                    parsed.getQueryInitiatorChannelCode().trim()
                );
            }
            if (!isBlank(parsed.getQueryInitiatorParticipantCode())) {
                view.setSenderParticipantCode(
                    parsed.getQueryInitiatorParticipantCode().trim()
                );
            }
            view.setQueryDate(parsed.getQueryDate());
            view.setQueryId(parsed.getQueryId());
            view.setQueryContent(parsed.getQueryContent());
        } catch (RuntimeException ex) {
            // 历史异常载荷不影响列表返回，记录告警便于排查达梦/XML 解析问题
            log.warn(
                "解析下行 CCM.009 原始 XML 失败（instanceId={}，messageId={}）: {}",
                record.getId(),
                record.getMessageId(),
                ex.getMessage()
            );
        }
        return view;
    }

    /**
     * 按页面提交内容生成并投递一条公共控制报文。
     *
     * <p>实现要点：先规范化报文编号；CCM014 由票交所向所有直连渠道广播，不接受单一目标渠道，
     * 生成一条接收方为 `999999` 的全市场广播报文并按外部下行配置登记任务；其余报文先校验
     * 目标渠道，再按内部/外部目标投递。CCM007 投递完成后还必须把目标渠道会话置为 `FORCED_OUT`。
     * CCM014 广播报文、Outbox 和 `MbrId` 渠道运行状态同事务提交。
     *
     * <p>失败语义：字段非法、明细为空/过多、退出原因超长或为空、状态类型非法、被通知渠道
     * 重复或非法、CCM014 指定单一目标渠道、存在外部渠道但未配置回调地址时抛出
     * BusinessValidationException，调用方不得把失败响应当作已发送。
     *
     * @param request 页面提交的报文编号、目标渠道和载荷。
     *
     * @return 返回内部处理、真实下行队列或全市场广播的结果。
     */
    @Transactional
    public PublicControlSendResult send(PublicControlMessageRequest request) {
        if (request == null) {
            throw new BusinessValidationException(
                "PUBLIC_CONTROL_REQUEST_REQUIRED",
                "公共控制发送请求不能为空"
            );
        }
        String messageCode = resolveMessageCode(request.getMessageCode());
        if (CCM014.equals(messageCode)) {
            return sendBroadcast(request);
        }
        if (CCM013.equals(messageCode)) {
            return sendCertificateNotice(request);
        }
        if (CCM008.equals(messageCode)) {
            return sendFreeFormatNotice(request);
        }
        if (CCM007.equals(messageCode)
            && !isBlank(request.getDeliveryScope())
            && !"SINGLE".equalsIgnoreCase(trim(request.getDeliveryScope()))) {
            throw new BusinessValidationException(
                "PUBLIC_CONTROL_PAYLOAD_MISMATCH",
                "CCM007 强制退出登录通知只支持单渠道下发，不支持广播"
            );
        }
        boolean noticeBroadcast = (CCM001.equals(messageCode) || CCM002.equals(messageCode))
            && "BROADCAST".equals(resolveNoticeDeliveryScope(request.getDeliveryScope()));
        String targetChannel = null;
        boolean internal = false;
        if (noticeBroadcast) {
            if (!isBlank(request.getTargetChannelCode())) {
                throw new BusinessValidationException(
                    "PUBLIC_CONTROL_TARGET_NOT_APPLICABLE",
                    messageCode + " 全市场广播不能指定单一目标渠道"
                );
            }
        } else {
            targetChannel = requireTargetChannel(request.getTargetChannelCode());
            PublicControlTarget resolvedTarget = requireKnownTarget(targetChannel);
            if (CCM007.equals(messageCode)
                && isSupplyChainChannelType(resolvedTarget.getChannelType())) {
                throw new BusinessValidationException(
                    "CHANNEL_TYPE_NOT_APPLICABLE",
                    "按附录1规范，供应链平台渠道（MT05）不适用 CCM.007.002 强制退出登录通知：" + targetChannel
                );
            }
            if (CCM007.equals(messageCode)
                && !channelSessionService.isLoggedIn(targetChannel)) {
                throw new BusinessValidationException(
                    "FORCE_LOGOUT_TARGET_NOT_LOGGED_IN",
                    "强制退出目标渠道当前未登录：" + targetChannel
                );
            }
            internal = properties.isInternalSimulatedTarget(targetChannel);
            if (!internal && !externalDownlinkConfigured(targetChannel)) {
                throw new BusinessValidationException(
                    "DOWNLINK_ENDPOINT_NOT_CONFIGURED",
                    "目标渠道不是内部虚拟主体，且未配置外部票据系统下行回调地址"
                );
            }
        }
        String messageId = messageIdService.nextExchangeMessageId();
        LocalDateTime createdAt = LocalDateTime.now(clock);
        String xml;
        String noticeContent = null;
        if (CCM001.equals(messageCode)) {
            requireEmpty(request.getCommonData(), "CCM001 不能携带基础数据明细");
            requireEmpty(
                request.getNotifiedChannelCodes(),
                "CCM001 不能携带故障通知渠道"
            );
            requireBlank(
                request.getNoticeContent(),
                "CCM001 不能携带强制退出原因"
            );
            requireBlank(request.getStatusType(), "CCM001 不能携带状态变更类型");
            requireBlank(request.getCertificateChangeType(), "CCM001 不能携带证书变更类型");
            requireNoFreeFormatPayload(request, "CCM001");
            List<PublicControlBusinessDay> days =
                buildBusinessDays(request.getBusinessDays());
            List<PublicControlExtensionInfo> extensions =
                buildExtensions(request.getExtensions());
            businessCalendarService.record(days);
            xml = signCdesIfAvailable(
                xmlWriter.ccm001(messageId, createdAt, days, extensions)
            );
        } else if (CCM002.equals(messageCode)) {
            requireEmpty(request.getBusinessDays(), "CCM002 不能携带营业日明细");
            requireEmpty(
                request.getNotifiedChannelCodes(),
                "CCM002 不能携带故障通知渠道"
            );
            requireBlank(
                request.getNoticeContent(),
                "CCM002 不能携带强制退出原因"
            );
            requireBlank(request.getStatusType(), "CCM002 不能携带状态变更类型");
            requireBlank(request.getCertificateChangeType(), "CCM002 不能携带证书变更类型");
            requireNoFreeFormatPayload(request, "CCM002");
            List<PublicControlDataChange> changes =
                buildDataChanges(request.getCommonData());
            List<PublicControlExtensionInfo> extensions =
                buildExtensions(request.getExtensions());
            xml = signCdesIfAvailable(
                xmlWriter.ccm002(messageId, createdAt, changes, extensions)
            );
        } else if (CCM007.equals(messageCode)) {
            requireEmpty(request.getBusinessDays(), "CCM007 不能携带营业日明细");
            requireEmpty(request.getCommonData(), "CCM007 不能携带基础数据明细");
            requireEmpty(
                request.getNotifiedChannelCodes(),
                "CCM007 不能携带故障通知渠道"
            );
            requireBlank(request.getStatusType(), "CCM007 不能携带状态变更类型");
            requireBlank(request.getCertificateChangeType(), "CCM007 不能携带证书变更类型");
            requireNoFreeFormatPayload(request, "CCM007");
            noticeContent = requireLength(
                request.getNoticeContent(),
                MAX_NOTICE_CONTENT_LENGTH,
                "NOTICE_CONTENT_INVALID",
                "强制退出原因必须为 1 至 150 字"
            );
            List<PublicControlExtensionInfo> extensions =
                buildExtensions(request.getExtensions());
            xml = xmlWriter.ccm007(messageId, createdAt, noticeContent, extensions);
        } else {
            throw new BusinessValidationException(
                "PUBLIC_CONTROL_MESSAGE_UNSUPPORTED",
                "只支持 CCM.001.002、CCM.002.002、CCM.007.002、CCM.008.002、CCM.013.002 或 CCM.014.002"
            );
        }
        if (noticeBroadcast) {
            return deliverMarketBroadcast(messageCode, messageId, xml);
        }
        PublicControlSendResult result =
            deliver(messageCode, messageId, xml, targetChannel, internal);
        if (CCM007.equals(messageCode)) {
            MessageRecord notice = messageMapper.findById(result.getMessageInstanceId());
            channelSessionService.applyForcedLogout(
                targetChannel,
                notice,
                noticeContent
            );
        }
        return result;
    }

    /**
     * 生成一条全市场广播的 `CCM.014.002`，并同事务更新被通知渠道运行状态。
     *
     * <p>实现要点：CCM014 按规范由票交所向所有直连渠道广播，191 字节报文头的接收方和
     * `OrigReceiver` 统一填写 `999999`，不读取页面目标渠道。存在外部直连渠道时按各外部渠道
     * 解析出的最终回调地址去重扇出 Outbox（共享同一广播下行计划，保留单条 `999999` 报文）；
     * 全部为内部渠道时只在本机记录报文。广播报文生成后按 `MbrId` 更新 `sim_channel_operating_status`，
     * 状态更新失败时报文和 Outbox 一起回滚。
     *
     * <p>失败语义：指定单一目标渠道、状态类型非法、渠道列表为空/重复/非法、扩展属性为空、
     * 目标渠道清单为空、存在外部渠道但未配置回调地址时抛出 BusinessValidationException。
     *
     * @param request 页面提交的 CCM014 状态类型、被通知渠道和扩展属性。
     *
     * @return 返回全市场广播的报文、下行任务和状态更新结果。
     */
    private PublicControlSendResult sendBroadcast(PublicControlMessageRequest request) {
        if (!isBlank(request.getTargetChannelCode())) {
            throw new BusinessValidationException(
                "PUBLIC_CONTROL_TARGET_NOT_APPLICABLE",
                "CCM014 由票交所向所有直连渠道广播，不能指定单一目标渠道"
            );
        }
        requireEmpty(request.getBusinessDays(), "CCM014 不能携带营业日明细");
        requireEmpty(request.getCommonData(), "CCM014 不能携带基础数据明细");
        requireBlank(
            request.getNoticeContent(),
            "CCM014 不能携带强制退出原因"
        );
        requireBlank(request.getCertificateChangeType(), "CCM014 不能携带证书变更类型");
        requireNoFreeFormatPayload(request, "CCM014");
        String statusType = requireEnum(
            request.getStatusType(),
            "CHANNEL_STATUS_INVALID",
            "状态变更类型必须为 FA00（故障）或 FA01（正常）",
            MEM_SYS_STATUSES
        );
        List<PublicControlTarget> targets = targets();
        if (targets.isEmpty()) {
            throw new BusinessValidationException(
                "PUBLIC_CONTROL_TARGETS_REQUIRED",
                "没有可广播的直连业务办理渠道"
            );
        }
        List<String> notifiedChannelCodes = buildNotifiedChannels(
            request.getNotifiedChannelCodes(),
            targets
        );
        List<PublicControlExtensionInfo> extensions =
            buildExtensions(request.getExtensions());
        List<PublicControlTarget> ccm014BroadcastCandidates = new ArrayList<PublicControlTarget>();
        for (PublicControlTarget candidate : targets) {
            if (!isSupplyChainChannelType(candidate.getChannelType())) {
                ccm014BroadcastCandidates.add(candidate);
            }
        }
        List<String> broadcastTargets = resolveBroadcastOutboxTargets(
            CCM014,
            ccm014BroadcastCandidates
        );
        boolean hasExternalTarget = !broadcastTargets.isEmpty();
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.ccm014(
            messageId,
            LocalDateTime.now(clock),
            statusType,
            notifiedChannelCodes,
            extensions
        );
        TransportHeader header = headerFactory.outgoing(
            CCM014,
            messageId,
            properties.getExchangeChannelCode(),
            BROADCAST_CHANNEL_CODE,
            properties.getExchangeChannelCode(),
            BROADCAST_CHANNEL_CODE,
            "D"
        );
        MessageRecord generated = messageRecorder.recordGenerated(
            CCM014,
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
        List<OutboxRecord> outboxes = enqueueBroadcastOutboxes(
            generated,
            broadcastTargets
        );
        operatingStatusService.applyStatuses(
            notifiedChannelCodes,
            statusType,
            generated
        );
        List<Long> outboxIds = extractOutboxIds(outboxes);
        String resultMessage = outboxes.size() > 1
            ? "已按全市场广播生成 CCM.014.002，接收方 999999，已按去重后的外部回调地址扇出 "
                + outboxes.size()
                + " 条下行任务"
            : "已按全市场广播生成 CCM.014.002，接收方 999999";
        return new PublicControlSendResult(
            CCM014,
            messageId,
            generated.getId(),
            "BROADCAST",
            hasExternalTarget ? "GENERATED" : "COMPLETED",
            BROADCAST_CHANNEL_CODE,
            outboxIds.isEmpty() ? null : outboxIds.get(0),
            outboxIds,
            outboxes.isEmpty() ? "NOT_REQUIRED" : outboxes.get(0).getSendStatus(),
            resultMessage
        );
    }

    /**
     * 生成并投递一条下行 `CCM.013.002` 数字证书绑定通知。
     *
     * <p>实现要点：按页面选择组装 `CertNtfctnInf/ChngTp` 和可选扩展属性，提取下行报文体后
     * 用票交所当前数字证书生成 PKCS#7 签名并写入 `CdesSgntr`；`SINGLE` 模式按目标渠道走
     * 内部记录或真实下行，`BROADCAST` 模式按全市场广播使用接收方 `999999` 并只登记一条下行任务。
     *
     * <p>失败语义：变更类型非法、下发范围非法、载荷字段混用、广播时指定单一目标渠道、
     * 没有可选渠道或存在外部渠道但未配置回调地址时抛出 BusinessValidationException。
     *
     * @param request 页面提交的证书变更类型、下发范围和目标渠道。
     *
     * @return 返回内部记录、真实下行或全市场广播的结果。
     */
    /**
     * 生成并投递票交所主动发起的下行 `CCM.008.002` 自由格式信息（场景1：单渠道或 999999 全市场广播）。
     *
     * <p>实现要点：按 down/CCM.008.002 组装，发起方固定为票交所（000000 / 000000000），
     * 无签名节点；单渠道模式支持可选 9 位接收方参与者代码（或平台 `0`），全市场广播模式
     * 接收方固定为 999999 / 999999999；附件按规范下行上限 2,097,152 字符校验合法 Base64，
     * 并与 17 种白名单文件扩展名成对出现。
     */
    private PublicControlSendResult sendFreeFormatNotice(
        PublicControlMessageRequest request
    ) {
        requireEmpty(request.getBusinessDays(), "CCM008 不能携带营业日明细");
        requireEmpty(request.getCommonData(), "CCM008 不能携带基础数据明细");
        requireEmpty(
            request.getNotifiedChannelCodes(),
            "CCM008 不能携带故障通知渠道"
        );
        requireBlank(request.getNoticeContent(), "CCM008 不能携带强制退出原因");
        requireBlank(request.getStatusType(), "CCM008 不能携带状态变更类型");
        requireBlank(request.getCertificateChangeType(), "CCM008 不能携带证书变更类型");
        String scope = resolveNoticeDeliveryScope(request.getDeliveryScope());
        String content = requireLength(
            request.getFreeFormatContent(),
            MAX_FREE_FORMAT_CONTENT_LENGTH,
            "FREE_FORMAT_CONTENT_INVALID",
            "自由格式正文必须为 1 至 1000 字符"
        );
        String attachment = normalizeDownlinkAttachment(
            request.getAttachmentBase64(),
            request.getFileSuffix()
        );
        String fileSuffix = attachment == null ? null : trim(request.getFileSuffix());
        List<PublicControlExtensionInfo> extensions =
            buildExtensions(request.getExtensions());
        String messageId = messageIdService.nextExchangeMessageId();
        LocalDateTime createdAt = LocalDateTime.now(clock);
        if ("BROADCAST".equals(scope)) {
            if (!isBlank(request.getTargetChannelCode())) {
                throw new BusinessValidationException(
                    "PUBLIC_CONTROL_TARGET_NOT_APPLICABLE",
                    "CCM008 全市场广播不能指定单一目标渠道"
                );
            }
            if (!isBlank(request.getTargetParticipantCode())) {
                throw new BusinessValidationException(
                    "PUBLIC_CONTROL_TARGET_NOT_APPLICABLE",
                    "CCM008 全市场广播不能指定单一接收方机构参与者"
                );
            }
            String xml = xmlWriter.ccm008Down(
                messageId,
                createdAt,
                properties.getExchangeChannelCode(),
                EXCHANGE_PARTICIPANT_CODE,
                BROADCAST_CHANNEL_CODE,
                BROADCAST_PARTICIPANT_CODE,
                content,
                attachment,
                fileSuffix,
                extensions
            );
            return deliverMarketBroadcast(CCM008, messageId, xml);
        }
        String targetChannel = requireTargetChannel(request.getTargetChannelCode());
        requireKnownTarget(targetChannel);
        String targetParticipant = normalizeDownlinkReceiverParticipant(
            targetChannel,
            request.getTargetParticipantCode()
        );
        boolean internal = properties.isInternalSimulatedTarget(targetChannel);
        if (!internal && !externalDownlinkConfigured(targetChannel)) {
            throw new BusinessValidationException(
                "DOWNLINK_ENDPOINT_NOT_CONFIGURED",
                "目标渠道不是内部虚拟主体，且未配置外部票据系统下行回调地址"
            );
        }
        String xml = xmlWriter.ccm008Down(
            messageId,
            createdAt,
            properties.getExchangeChannelCode(),
            EXCHANGE_PARTICIPANT_CODE,
            targetChannel,
            targetParticipant,
            content,
            attachment,
            fileSuffix,
            extensions
        );
        return deliver(CCM008, messageId, xml, targetChannel, internal);
    }

    private String normalizeDownlinkAttachment(String rawAttachment, String rawSuffix) {
        String attachment = rawAttachment == null ? "" : rawAttachment.trim();
        String suffix = trim(rawSuffix);
        if (attachment.isEmpty()) {
            if (!suffix.isEmpty()) {
                throw new BusinessValidationException(
                    "FREE_FORMAT_ATTACHMENT_INVALID",
                    "填写文件扩展名时附件内容不能为空"
                );
            }
            return null;
        }
        String compact = attachment.replaceAll("\\s", "");
        if (compact.length() > DOWNLINK_ATTACHMENT_MAX_LENGTH) {
            throw new BusinessValidationException(
                "FREE_FORMAT_ATTACHMENT_INVALID",
                "下行自由格式附件不能超过 2,097,152 字符"
            );
        }
        if (compact.isEmpty()
            || compact.length() % 4 != 0
            || !compact.matches("[A-Za-z0-9+/]+={0,2}")) {
            throw new BusinessValidationException(
                "FREE_FORMAT_ATTACHMENT_INVALID",
                "自由格式附件必须为合法的 Base64 文本"
            );
        }
        try {
            Base64.getDecoder().decode(compact);
        } catch (IllegalArgumentException exception) {
            throw new BusinessValidationException(
                "FREE_FORMAT_ATTACHMENT_INVALID",
                "自由格式附件必须为合法的 Base64 文本"
            );
        }
        if (suffix.isEmpty()) {
            throw new BusinessValidationException(
                "FREE_FORMAT_SUFFIX_REQUIRED",
                "自由格式报文带附件时文件扩展名不能为空"
            );
        }
        if (!suffix.matches("[a-zA-Z0-9]{1,4}")
            || !ALLOWED_FREE_FORMAT_SUFFIXES.contains(suffix.toLowerCase(Locale.ROOT))) {
            throw new BusinessValidationException(
                "FREE_FORMAT_SUFFIX_INVALID",
                "文件扩展名不在公共控制分册允许的范围内"
            );
        }
        return compact;
    }

    private String normalizeDownlinkReceiverParticipant(
        String targetChannel,
        String rawParticipant
    ) {
        String participant = trim(rawParticipant);
        if (participant.isEmpty()) {
            return null;
        }
        if (PLATFORM_PARTICIPANT.equals(participant)) {
            return participant;
        }
        if (!participant.matches("[0-9]{9}")) {
            throw new BusinessValidationException(
                "FREE_FORMAT_PARTICIPANT_INVALID",
                "接收方机构参与者代码必须为 9 位数字或平台标识 0"
            );
        }
        SimulatorProperties.Participant configured =
            properties.findByChannelCode(targetChannel);
        if (configured != null
            && !isBlank(configured.getParticipantCode())
            && trim(configured.getParticipantCode()).equals(participant)) {
            return participant;
        }
        BranchParticipantRecord branch = subjectMapper.findBranch(
            targetChannel,
            participant
        );
        if (branch == null || !isActiveStatus(branch.getBranchStatus())) {
            throw new BusinessValidationException(
                "FREE_FORMAT_PARTICIPANT_INVALID",
                "接收方渠道与机构参与者不存在或已停用"
            );
        }
        return participant;
    }

    private void requireNoFreeFormatPayload(
        PublicControlMessageRequest request,
        String codeLabel
    ) {
        requireBlank(request.getFreeFormatContent(), codeLabel + " 不能携带自由格式正文");
        requireBlank(request.getAttachmentBase64(), codeLabel + " 不能携带自由格式附件");
        requireBlank(request.getFileSuffix(), codeLabel + " 不能携带附件扩展名");
        requireBlank(request.getTargetParticipantCode(), codeLabel + " 不能携带接收方机构参与者");
    }

    private PublicControlSendResult sendCertificateNotice(
        PublicControlMessageRequest request
    ) {
        requireEmpty(request.getBusinessDays(), "CCM013 不能携带营业日明细");
        requireEmpty(request.getCommonData(), "CCM013 不能携带基础数据明细");
        requireEmpty(
            request.getNotifiedChannelCodes(),
            "CCM013 不能携带故障通知渠道"
        );
        requireBlank(
            request.getNoticeContent(),
            "CCM013 不能携带强制退出原因"
        );
        requireBlank(request.getStatusType(), "CCM013 不能携带状态变更类型");
        requireNoFreeFormatPayload(request, "CCM013");
        String changeType = requireEnum(
            request.getCertificateChangeType(),
            "CERTIFICATE_CHANGE_TYPE_INVALID",
            "证书变更类型必须为 CC00 新增或 CC02 撤销",
            CERTIFICATE_CHANGE_TYPES
        );
        String scope = resolveDeliveryScope(request.getDeliveryScope());
        boolean rotateExchangeCert = Boolean.TRUE.equals(
            request.getRotateExchangeCertificate()
        );
        if (rotateExchangeCert && !"CC00".equals(changeType)) {
            throw new BusinessValidationException(
                "CERTIFICATE_ROTATE_NOT_APPLICABLE",
                "仅 CC00 新增/更换证书支持先轮换票交所证书，CC02 撤销不支持轮换"
            );
        }
        List<PublicControlExtensionInfo> extensions =
            buildExtensions(request.getExtensions());
        boolean broadcast = "BROADCAST".equals(scope);
        String targetChannel = null;
        boolean internal = false;
        List<String> broadcastTargets = Collections.emptyList();
        if (broadcast) {
            if (!isBlank(request.getTargetChannelCode())) {
                throw new BusinessValidationException(
                    "PUBLIC_CONTROL_TARGET_NOT_APPLICABLE",
                    "CCM013 全市场广播不能指定单一目标渠道"
                );
            }
            List<PublicControlTarget> allTargets = targets();
            if (allTargets.isEmpty()) {
                throw new BusinessValidationException(
                    "PUBLIC_CONTROL_TARGETS_REQUIRED",
                    "没有可广播的直连业务办理渠道"
                );
            }
            broadcastTargets = resolveBroadcastOutboxTargets(CCM013, allTargets);
        } else {
            targetChannel = requireTargetChannel(request.getTargetChannelCode());
            requireKnownTarget(targetChannel);
            internal = properties.isInternalSimulatedTarget(targetChannel);
            if (!internal && !externalDownlinkConfigured(targetChannel)) {
                throw new BusinessValidationException(
                    "DOWNLINK_ENDPOINT_NOT_CONFIGURED",
                    "目标渠道不是内部虚拟主体，且未配置外部票据系统下行回调地址"
                );
            }
        }
        Ccm013CertificateService.CertificateBackup exchangeBackup = rotateExchangeCert
            ? certificateService.backupExchangeCertificate()
            : null;
        try {
            if (rotateExchangeCert) {
                certificateService.rotateExchangeCertificate();
            }
            String messageId = messageIdService.nextExchangeMessageId();
            String xml = xmlWriter.ccm013Down(
                messageId,
                LocalDateTime.now(clock),
                changeType,
                extensions,
                "SIMULATED"
            );
            String mainBody = certificateService.extractMainBody(xml);
            xml = certificateService.applySignature(
                xml,
                "CdesSgntr",
                certificateService.signAsExchange(mainBody)
            );
            String fingerprint = certificateService.exchangeCertificate()
                .getFingerprint();
            if (broadcast) {
                return deliverCertificateBroadcast(
                    messageId,
                    xml,
                    fingerprint,
                    broadcastTargets
                );
            }
            PublicControlSendResult result = deliver(
                CCM013,
                messageId,
                xml,
                targetChannel,
                internal
            );
            return new PublicControlSendResult(
                result.getMessageCode(),
                result.getMessageId(),
                result.getMessageInstanceId(),
                result.getDeliveryMode(),
                result.getStatus(),
                result.getTargetChannelCode(),
                result.getOutboxId(),
                result.getSendStatus(),
                result.getResultMessage()
                    + "；签名证书指纹 "
                    + fingerprint
            );
        } catch (RuntimeException exception) {
            if (exchangeBackup != null) {
                certificateService.restoreCertificate(exchangeBackup);
            }
            throw exception;
        }
    }

    /**
     * 生成一条全市场广播的下行 `CCM.013.002`。
     *
     * <p>实现要点：报文头接收方和 `OrigReceiver` 固定为 `999999`；存在外部直连渠道时
     * 按各外部渠道解析出的最终回调地址去重扇出 Outbox（共享同一广播下行计划，保留单条
     * `999999` 报文），全部为内部渠道时只在本机记录报文。票交所更换证书的场景与 CCM014 一样
     * 按广播处理，不按页面的单一目标下发。
     *
     * <p>失败语义：没有可广播渠道或存在外部渠道但未配置回调地址时抛出
     * BusinessValidationException。
     *
     * @param messageId 已生成的报文标识号。
     * @param xml 已签名的 CCM013 XML。
     * @param fingerprint 本次签名证书指纹。
     * @param broadcastTargets 已解析去重后的外部广播扇出目标清单。
     *
     * @return 返回全市场广播的报文和下行任务结果。
     */
    private PublicControlSendResult deliverCertificateBroadcast(
        String messageId,
        String xml,
        String fingerprint,
        List<String> broadcastTargets
    ) {
        boolean hasExternalTarget = !broadcastTargets.isEmpty();
        TransportHeader header = headerFactory.outgoing(
            CCM013,
            messageId,
            properties.getExchangeChannelCode(),
            BROADCAST_CHANNEL_CODE,
            properties.getExchangeChannelCode(),
            BROADCAST_CHANNEL_CODE,
            "D"
        );
        MessageRecord generated = messageRecorder.recordGenerated(
            CCM013,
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
        markSignatureAudit(CCM013, generated.getId());
        List<OutboxRecord> outboxes = enqueueBroadcastOutboxes(
            generated,
            broadcastTargets
        );
        List<Long> outboxIds = extractOutboxIds(outboxes);
        String resultMessage = outboxes.size() > 1
            ? "已按全市场广播生成 CCM.013.002，接收方 999999，已按去重后的外部回调地址扇出 "
                + outboxes.size()
                + " 条下行任务；签名证书指纹 "
                + fingerprint
            : "已按全市场广播生成 CCM.013.002，接收方 999999；签名证书指纹 "
                + fingerprint;
        return new PublicControlSendResult(
            CCM013,
            messageId,
            generated.getId(),
            "BROADCAST",
            hasExternalTarget ? "GENERATED" : "COMPLETED",
            BROADCAST_CHANNEL_CODE,
            outboxIds.isEmpty() ? null : outboxIds.get(0),
            outboxIds,
            outboxes.isEmpty() ? "NOT_REQUIRED" : outboxes.get(0).getSendStatus(),
            resultMessage
        );
    }

    /**
     * 解析全市场广播（999999）需要扇出的外部下行目标清单（按最终回调地址去重）。
     *
     * <p>实现要点：筛选全部非内部虚拟直连渠道；先为配置了专属回调地址的外部渠道按渠道代码
     * 升序收集去重后的地址，再为未配置专属地址的外部渠道解析广播默认回调地址（若非空且尚未
     * 被专属地址覆盖，则以 {@code 999999} 登记一条默认广播任务）。存在外部直连渠道但全部无法
     * 解析出可用地址时，抛出 {@code DOWNLINK_ENDPOINT_NOT_CONFIGURED}。
     *
     * @param targets 全部有效公共控制目标渠道。
     *
     * @return 按最终回调地址去重后的广播 Outbox 目标代码列表；全为内部渠道时返回空列表。
     */
    private List<String> resolveBroadcastOutboxTargets(
        String messageCode,
        List<PublicControlTarget> targets
    ) {
        List<String> externalChannels = new ArrayList<String>();
        for (PublicControlTarget target : targets) {
            if (!target.isInternal()) {
                externalChannels.add(target.getChannelCode());
            }
        }
        if (externalChannels.isEmpty()) {
            return Collections.emptyList();
        }
        Map<String, String> urlToTarget = new LinkedHashMap<String, String>();
        boolean hasDefaultFallbackChannel = false;
        for (String channelCode : externalChannels) {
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
            outboxes.add(
                outboxService.enqueueBroadcastTarget(generated, target, sequence++)
            );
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

    /**
     * 规范化 CCM013 的下发范围。
     *
     * <p>实现要点：空值默认 `SINGLE`，兼容大小写；只允许 `SINGLE` 和 `BROADCAST`，
     * 其他值返回稳定错误码，避免页面误传时悄悄改变下发范围。
     *
     * @param value 页面提交的下发范围。
     *
     * @return 返回 `SINGLE` 或 `BROADCAST`。
     */
    private String resolveDeliveryScope(String value) {
        String scope = trim(value).toUpperCase(java.util.Locale.ROOT);
        if (scope.isEmpty()) {
            return "SINGLE";
        }
        for (String candidate : DELIVERY_SCOPES) {
            if (candidate.equals(scope)) {
                return candidate;
            }
        }
        throw new BusinessValidationException(
            "CERTIFICATE_DELIVERY_SCOPE_INVALID",
            "证书下发范围必须为 SINGLE（单个渠道）或 BROADCAST（全市场广播）"
        );
    }

    /**
     * 生成并投递 `CCM.004.002` 系统状态变更通知，供日切推进业务日期时使用。
     *
     * <p>实现要点：按票交所口径携带原系统日期、当前系统日期、原系统状态和当前系统状态；
     * 目标渠道、内部/外部路由与公共控制页面发送保持一致。
     *
     * @param targetChannel 目标业务办理渠道。
     * @param originalDate 切日前系统日期。
     * @param currentDate 切日后系统日期。
     * @param originalStatus 原系统状态，日切场景为 `SS01` 日终阶段。
     * @param currentStatus 当前系统状态，日切场景为 `SS00` 营业阶段。
     *
     * @return 返回内部处理或真实下行队列的结果。
     */
    @Transactional
    public PublicControlSendResult sendSystemStatusChange(
        String targetChannel,
        LocalDate originalDate,
        LocalDate currentDate,
        String originalStatus,
        String currentStatus
    ) {
        String target = requireTargetChannel(targetChannel);
        boolean internal = properties.isInternalSimulatedTarget(target);
        if (!internal && !externalDownlinkConfigured(target)) {
            throw new BusinessValidationException(
                "DOWNLINK_ENDPOINT_NOT_CONFIGURED",
                "目标渠道不是内部虚拟主体，且未配置外部票据系统下行回调地址"
            );
        }
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = signCdesIfAvailable(xmlWriter.ccm004(
            messageId,
            LocalDateTime.now(clock),
            originalDate,
            currentDate,
            originalStatus,
            currentStatus
        ));
        return deliver(CCM004, messageId, xml, target, internal);
    }

    /**
     * 使用与 CCM.013 同源的票交所 SM2 私钥对含 CdesSgntr 的下行报文加裸签。
     */
    private String signCdesIfAvailable(String xml) {
        return certificateService != null ? certificateService.signCdes(xml) : xml;
    }

    /**
     * 更新已签名公共控制下行报文的签名审计状态。
     */
    private void markSignatureAudit(String messageCode, Long messageInstanceId) {
        if (messageInstanceId == null || certificateService == null) {
            return;
        }
        if (CCM013.equals(messageCode)) {
            messageMapper.updatePayloadSignatureResult(messageInstanceId, "SIGNED_PKCS7");
        } else if (CCM001.equals(messageCode)
            || CCM002.equals(messageCode)
            || CCM004.equals(messageCode)) {
            messageMapper.updatePayloadSignatureResult(messageInstanceId, "SIGNED_SM2");
        }
    }

    /**
     * 保存已生成的公共控制报文，并按内部/外部目标登记投递结果。
     *
     * <p>实现要点：统一处理报文头、报文留痕和 Outbox 登记；内部虚拟目标只返回本机完成结果，
     * 外部目标返回真实下行任务号。
     *
     * @param messageCode 报文编号，用于报文留痕、XSD 校验和发送记录筛选。
     * @param messageId 报文标识号。
     * @param xml 已组装的 XML。
     * @param targetChannel 目标业务办理渠道，决定内部只留报文还是登记真实下行。
     * @param internal 是否内部虚拟目标。
     *
     * @return 返回内部处理或真实下行队列的结果。
     */
    /**
     * 解析 CCM001/CCM002 的下发范围；未填写时默认 SINGLE 兼容既有调用方。
     */
    private String resolveNoticeDeliveryScope(String value) {
        String text = trim(value);
        if (text.isEmpty()) {
            return "SINGLE";
        }
        return requireEnum(
            text,
            "DELIVERY_SCOPE_INVALID",
            "下发范围必须为 SINGLE（单渠道）或 BROADCAST（全市场广播 999999）",
            DELIVERY_SCOPES
        );
    }

    /**
     * 按全市场广播（999999）生成并投递 CCM001/CCM002 下行报文。
     */
    private PublicControlSendResult deliverMarketBroadcast(
        String messageCode,
        String messageId,
        String xml
    ) {
        List<PublicControlTarget> targets = targets();
        if (targets.isEmpty()) {
            throw new BusinessValidationException(
                "PUBLIC_CONTROL_TARGETS_REQUIRED",
                "没有可广播的直连业务办理渠道"
            );
        }
        List<String> broadcastTargets = resolveBroadcastOutboxTargets(messageCode, targets);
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
        markSignatureAudit(messageCode, generated.getId());
        List<OutboxRecord> outboxes = enqueueBroadcastOutboxes(
            generated,
            broadcastTargets
        );
        List<Long> outboxIds = extractOutboxIds(outboxes);
        String resultMessage = outboxes.size() > 1
            ? "已按全市场广播生成 " + messageCode + "，接收方 999999，已按去重后的外部回调地址扇出 "
                + outboxes.size()
                + " 条下行任务"
            : "已按全市场广播生成 " + messageCode + "，接收方 999999";
        return new PublicControlSendResult(
            messageCode,
            messageId,
            generated.getId(),
            "BROADCAST",
            hasExternalTarget ? "GENERATED" : "COMPLETED",
            BROADCAST_CHANNEL_CODE,
            outboxIds.isEmpty() ? null : outboxIds.get(0),
            outboxIds,
            outboxes.isEmpty() ? "NOT_REQUIRED" : outboxes.get(0).getSendStatus(),
            resultMessage
        );
    }

    private PublicControlSendResult deliver(
        String messageCode,
        String messageId,
        String xml,
        String targetChannel,
        boolean internal
    ) {
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            messageId,
            properties.getExchangeChannelCode(),
            targetChannel,
            properties.getExchangeChannelCode(),
            targetChannel,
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
            logicalDirection(targetChannel),
            internal ? "COMPLETED" : "GENERATED"
        );
        markSignatureAudit(messageCode, generated.getId());
        OutboxRecord outbox = outboxService.enqueueToA(generated, 1);
        if (internal) {
            return new PublicControlSendResult(
                messageCode,
                messageId,
                generated.getId(),
                "INTERNAL",
                "COMPLETED",
                targetChannel,
                null,
                "NOT_REQUIRED",
                "已在本机记录报文，不发送 HTTP 下行"
            );
        }
        return new PublicControlSendResult(
            messageCode,
            messageId,
            generated.getId(),
            "DOWNLINK",
            "GENERATED",
            targetChannel,
            outbox.getId(),
            outbox.getSendStatus(),
            "已生成报文并登记真实下行任务"
        );
    }

    /**
     * 规范化页面提交的报文编号，兼容 CCM001/CCM002/CCM007/CCM014 简写。
     *
     * <p>实现要点：只接受公共控制分册的营业日调整、基础数据变更、强制退出和故障通知；
     * 空白或其它编号直接返回稳定错误码，避免误把其他 CCM 报文当作本期已实现能力。
     *
     * @param value 页面提交的报文编号。
     *
     * @return 返回完整的 CCM.001.002、CCM.002.002、CCM.007.002 或 CCM.014.002。
     */
    private String resolveMessageCode(String value) {
        String code = trim(value);
        if ("CCM001".equalsIgnoreCase(code) || CCM001.equals(code)) {
            return CCM001;
        }
        if ("CCM002".equalsIgnoreCase(code) || CCM002.equals(code)) {
            return CCM002;
        }
        if ("CCM007".equalsIgnoreCase(code) || CCM007.equals(code)) {
            return CCM007;
        }
        if ("CCM008".equalsIgnoreCase(code) || CCM008.equals(code)) {
            return CCM008;
        }
        if ("CCM013".equalsIgnoreCase(code) || CCM013.equals(code)) {
            return CCM013;
        }
        if ("CCM014".equalsIgnoreCase(code) || CCM014.equals(code)) {
            return CCM014;
        }
        throw new BusinessValidationException(
            "PUBLIC_CONTROL_MESSAGE_UNSUPPORTED",
            "只支持 CCM.001.002 营业日调整、CCM.002.002 基础数据变更、"
                + "CCM.007.002 强制退出登录通知、CCM.008.002 自由格式信息下行、"
                + "CCM.013.002 数字证书绑定通知或 CCM.014.002 故障通知"
        );
    }

    /**
     * 校验目标渠道为 6 位数字，且不能是票交所自身。
     *
     * <p>实现要点：去空白后按 6 位数字校验；票交所渠道作为接收方没有业务意义，
     * 直接拒绝，避免页面构造出方向错误的报文。
     *
     * @param value 页面提交的目标渠道。
     *
     * @return 返回去除首尾空白的 6 位渠道代码。
     */
    private String requireTargetChannel(String value) {
        String target = trim(value);
        if (!target.matches("[0-9]{6}")) {
            throw new BusinessValidationException(
                "TARGET_CHANNEL_INVALID",
                "目标渠道必须为 6 位数字"
            );
        }
        if (target.equals(properties.getExchangeChannelCode())) {
            throw new BusinessValidationException(
                "TARGET_CHANNEL_INVALID",
                "目标渠道不能是票交所自身"
            );
        }
        return target;
    }

    /**
     * 校验目标渠道已登记且当前可用。
     *
     * <p>实现要点：复用公共控制目标列表，排除未登记、停用和票交所自身；不读取页面提交的
     * 渠道名称或状态，避免把任意 6 位数字当成真实渠道。
     *
     * @param targetChannel 6 位目标渠道代码。
     */
    private PublicControlTarget requireKnownTarget(String targetChannel) {
        PublicControlTarget target = findTarget(targets(), targetChannel);
        if (target == null) {
            throw new BusinessValidationException(
                "TARGET_CHANNEL_UNKNOWN",
                "目标渠道未登记或已停用：" + targetChannel
            );
        }
        return target;
    }

    /**
     * 校验并转换 CCM001 的营业日明细。
     *
     * <p>实现要点：要求 1 至 100 行；逐行解析 ISO 日期、规范节假日标识为 0/1，
     * 并拒绝同一请求内的重复日期，避免生成语义重复的 DtInf。
     *
     * @param rows 页面提交的营业日明细。
     *
     * @return 返回可用于 XML 组装的营业日列表。
     */
    private List<PublicControlBusinessDay> buildBusinessDays(
        List<PublicControlBusinessDayRequest> rows
    ) {
        requireRowCount(rows);
        List<PublicControlBusinessDay> result =
            new ArrayList<PublicControlBusinessDay>();
        Set<LocalDate> seen = new HashSet<LocalDate>();
        for (PublicControlBusinessDayRequest row : rows) {
            if (row == null) {
                throw new BusinessValidationException(
                    "BUSINESS_DATE_INVALID",
                    "营业日明细不能为空行"
                );
            }
            LocalDate date = requireDate(
                row.getDate(),
                "BUSINESS_DATE_INVALID",
                "营业日期必须为 yyyy-MM-dd"
            );
            if (!seen.add(date)) {
                throw new BusinessValidationException(
                    "BUSINESS_DATE_DUPLICATE",
                    "同一请求内不能重复填写营业日期：" + date
                );
            }
            String holidayMark = trim(row.getHolidayMark());
            if (holidayMark.isEmpty()) {
                holidayMark = "0";
            }
            if (!"0".equals(holidayMark) && !"1".equals(holidayMark)) {
                throw new BusinessValidationException(
                    "HOLIDAY_MARK_INVALID",
                    "节假日标识只能为 0（否）或 1（是）"
                );
            }
            PublicControlBusinessDay day = new PublicControlBusinessDay();
            day.setDate(date);
            day.setHolidayMark(holidayMark);
            result.add(day);
        }
        return result;
    }

    /**
     * 校验并转换 CCM002 的基础数据变更明细。
     *
     * <p>实现要点：要求 1 至 100 行；逐行校验变更类型、生效类型、生效日期、数据类别、
     * 数据代码、数据类型和数据值；FT00 的生效日期必须是当天，FT01 必须显式给日期。
     *
     * @param rows 页面提交的基础数据变更明细。
     *
     * @return 返回可用于 XML 组装的数据变更列表。
     */
    private List<PublicControlDataChange> buildDataChanges(
        List<PublicControlCommonDataRequest> rows
    ) {
        requireRowCount(rows);
        List<PublicControlDataChange> result =
            new ArrayList<PublicControlDataChange>();
        Set<String> keys = new HashSet<String>();
        LocalDate today = businessDateProvider.currentDate();
        for (PublicControlCommonDataRequest row : rows) {
            if (row == null) {
                throw new BusinessValidationException(
                    "COMMON_DATA_INVALID",
                    "基础数据明细不能为空行"
                );
            }
            String changeType = requireEnum(
                row.getChangeType(),
                "CHANGE_TYPE_INVALID",
                "变更类型必须为 CC00、CC01 或 CC02",
                CHANGE_TYPES
            );
            String effectiveType = requireEnum(
                row.getEffectiveType(),
                "EFFECTIVE_TYPE_INVALID",
                "生效类型必须为 FT00 或 FT01",
                EFFECTIVE_TYPES
            );
            LocalDate effectiveDate = resolveEffectiveDate(
                row.getEffectiveDate(),
                effectiveType,
                today
            );
            String dataClass = requireLength(
                row.getDataClass(),
                8,
                "DATA_CLASS_INVALID",
                "公共数据类别代码长度必须为 1 至 8"
            );
            String dataCode = requireLength(
                row.getDataCode(),
                8,
                "DATA_CODE_INVALID",
                "公共数据代码长度必须为 1 至 8"
            );
            String dataType = requireEnum(
                row.getDataType(),
                "DATA_TYPE_INVALID",
                "公共数据类型必须为 CT00、CT01、CT02、CT03 或 CT04",
                DATA_TYPES
            );
            if (commonDataCatalog != null) {
                PublicControlCommonDataItem catalogItem =
                    commonDataCatalog.findItem(dataClass, dataCode);
                if (catalogItem != null
                    && !isBlank(catalogItem.getDataType())
                    && !catalogItem.getDataType().equals(dataType)) {
                    throw new BusinessValidationException(
                        "COMMON_DATA_TYPE_MISMATCH",
                        "公共数据项 " + dataClass + "/" + dataCode
                            + " 在附录2中定义的数据类型为 " + catalogItem.getDataType()
                            + "，与上送的 " + dataType + " 不一致"
                    );
                }
            }
            String dataValue = requireLength(
                row.getDataValue(),
                300,
                "DATA_VALUE_INVALID",
                "公共数据值长度必须为 1 至 300"
            );
            requireTypedValue(dataType, dataValue);
            String key = dataClass + "|" + dataCode + "|" + dataType;
            if (!keys.add(key)) {
                throw new BusinessValidationException(
                    "COMMON_DATA_DUPLICATE",
                    "同一请求内不能重复填写相同数据类别、代码和类型"
                );
            }
            PublicControlDataChange change = new PublicControlDataChange();
            change.setChangeType(changeType);
            change.setEffectiveType(effectiveType);
            change.setEffectiveDate(effectiveDate);
            change.setDataClass(dataClass);
            change.setDataCode(dataCode);
            change.setDataType(dataType);
            change.setDataValue(dataValue);
            result.add(change);
        }
        return result;
    }

    /**
     * 校验并规范化 CCM014 的被通知渠道列表。
     *
     * <p>实现要点：要求 1 至 100 个渠道；逐个去空白后按 6 位数字校验，票交所自身不能作为
     * 被通知渠道；同一请求内不能重复，避免 `NdInf/MbrId` 出现语义重复项。
     *
     * @param values 页面提交的被通知渠道代码。
     * @param targets 当前可用渠道列表。
     *
     * @return 返回按页面顺序去重后的 6 位渠道代码列表。
     */
    private List<String> buildNotifiedChannels(
        List<String> values,
        List<PublicControlTarget> targets
    ) {
        requireRowCount(values);
        List<String> result = new ArrayList<String>();
        Set<String> seen = new HashSet<String>();
        for (String value : values) {
            String channelCode = trim(value);
            if (!channelCode.matches("[0-9]{6}")) {
                throw new BusinessValidationException(
                    "CHANNEL_CODE_INVALID",
                    "故障渠道代码必须为 6 位数字"
                );
            }
            if (channelCode.equals(properties.getExchangeChannelCode())) {
                throw new BusinessValidationException(
                    "CHANNEL_CODE_INVALID",
                    "故障渠道不能是票交所自身"
                );
            }
            if (!seen.add(channelCode)) {
                throw new BusinessValidationException(
                    "CHANNEL_CODE_DUPLICATE",
                    "同一请求内不能重复填写故障渠道：" + channelCode
                );
            }
            PublicControlTarget matched = findTarget(targets, channelCode);
            if (matched == null) {
                throw new BusinessValidationException(
                    "CHANNEL_CODE_UNKNOWN",
                    "被通知渠道未登记或已停用：" + channelCode
                );
            }
            if (isSupplyChainChannelType(matched.getChannelType())) {
                throw new BusinessValidationException(
                    "CHANNEL_TYPE_NOT_APPLICABLE",
                    "按附录1规范，供应链平台渠道（MT05）不适用 CCM.014.002 故障通知：" + channelCode
                );
            }
            result.add(channelCode);
        }
        return result;
    }

    /**
     * 查找渠道列表中与指定 6 位渠道代码匹配的条目。
     */
    private PublicControlTarget findTarget(
        List<PublicControlTarget> targets,
        String channelCode
    ) {
        for (PublicControlTarget target : targets) {
            if (channelCode.equals(target.getChannelCode())) {
                return target;
            }
        }
        return null;
    }

    private boolean isSupplyChainChannelType(String channelType) {
        String type = trim(channelType).toUpperCase(Locale.ROOT);
        return "MT05".equals(type) || "SUPPLY_CHAIN".equals(type);
    }

    /**
     * 校验并转换 CCM014 的可选扩展属性。
     *
     * <p>实现要点：允许为空；最多 100 行；每行的属性名 1—150 字符、属性值 1—500 字符，
     * 空行直接拒绝，避免生成只有空壳的 `ExtInf`。
     *
     * @param rows 页面提交的扩展属性。
     *
     * @return 返回可用于 XML 组装的扩展属性列表；没有填写时返回空列表。
     */
    private List<PublicControlExtensionInfo> buildExtensions(
        List<PublicControlExtensionRequest> rows
    ) {
        List<PublicControlExtensionInfo> result =
            new ArrayList<PublicControlExtensionInfo>();
        if (rows == null || rows.isEmpty()) {
            return result;
        }
        if (rows.size() > MAX_ROWS) {
            throw new BusinessValidationException(
                "PUBLIC_CONTROL_ROWS_TOO_MANY",
                "单次最多发送 " + MAX_ROWS + " 条扩展属性"
            );
        }
        for (PublicControlExtensionRequest row : rows) {
            if (row == null) {
                throw new BusinessValidationException(
                    "EXTENSION_INFO_INVALID",
                    "扩展属性不能为空行"
                );
            }
            PublicControlExtensionInfo extension = new PublicControlExtensionInfo();
            extension.setName(requireLength(
                row.getName(),
                150,
                "EXTENSION_NAME_INVALID",
                "扩展属性名长度必须为 1 至 150"
            ));
            extension.setValue(requireLength(
                row.getValue(),
                MAX_EXTENSION_VALUE_LENGTH,
                "EXTENSION_VALUE_INVALID",
                "扩展属性值长度必须为 1 至 " + MAX_EXTENSION_VALUE_LENGTH
            ));
            result.add(extension);
        }
        return result;
    }

    /**
     * 解析 CCM002 的生效日期，并落实立即生效/指定日生效规则。
     *
     * <p>实现要点：FT00 允许空值并补当天，但显式填写的日期必须等于当天；FT01 不允许空值，
     * 必须是合法 ISO 日期。该规则对应公共控制分册 2.2 的报文说明。
     *
     * @param value 页面提交的生效日期。
     * @param effectiveType 已校验的生效类型。
     * @param today 当前业务日期。
     *
     * @return 返回规范化后的生效日期。
     */
    private LocalDate resolveEffectiveDate(
        String value,
        String effectiveType,
        LocalDate today
    ) {
        String text = trim(value);
        if (text.isEmpty()) {
            if ("FT00".equals(effectiveType)) {
                return today;
            }
            throw new BusinessValidationException(
                "EFFECTIVE_DATE_INVALID",
                "指定日生效必须填写生效日期"
            );
        }
        LocalDate date = requireDate(
            text,
            "EFFECTIVE_DATE_INVALID",
            "生效日期必须为 yyyy-MM-dd"
        );
        if ("FT00".equals(effectiveType) && !date.equals(today)) {
            throw new BusinessValidationException(
                "EFFECTIVE_DATE_NOT_TODAY",
                "立即生效的生效日期必须为当前日期"
            );
        }
        if ("FT01".equals(effectiveType) && today != null && date.isBefore(today)) {
            throw new BusinessValidationException(
                "EFFECTIVE_DATE_IN_PAST",
                "指定日生效的生效日期不能早于当前营业日（" + today + "）"
            );
        }
        return date;
    }

    /**
     * 要求明细列表存在且不超过 100 行。
     *
     * <p>实现要点：空列表和空值统一返回 ROWS_REQUIRED，超限返回 ROWS_TOO_MANY；
     * 上限用于防止单次请求构造过大报文或过大的页面状态。
     *
     * @param rows 待校验的明细列表。
     */
    private void requireRowCount(List<?> rows) {
        if (rows == null || rows.isEmpty()) {
            throw new BusinessValidationException(
                "PUBLIC_CONTROL_ROWS_REQUIRED",
                "至少填写一条明细"
            );
        }
        if (rows.size() > MAX_ROWS) {
            throw new BusinessValidationException(
                "PUBLIC_CONTROL_ROWS_TOO_MANY",
                "单次最多发送 " + MAX_ROWS + " 条明细"
            );
        }
    }

    /**
     * 拒绝当前报文类型不应出现的另一类明细。
     *
     * <p>实现要点：CCM001 只接受营业日明细，CCM002 只接受基础数据明细，CCM007 只接受
     * 退出原因，CCM014 只接受状态类型、被通知渠道和扩展属性；页面误传另一侧字段时直接报错，
     * 避免生成一份语义混杂的报文。
     *
     * @param rows 另一类明细列表。
     * @param message 拒绝请求时返回的中文说明。
     */
    private void requireEmpty(List<?> rows, String message) {
        if (rows != null && !rows.isEmpty()) {
            throw new BusinessValidationException(
                "PUBLIC_CONTROL_PAYLOAD_MISMATCH",
                message
            );
        }
    }

    /**
     * 拒绝当前报文类型不应出现的退出原因或状态类型字段。
     *
     * <p>实现要点：CCM001/CCM002 不携带 `NtInf/Cnts` 和 `StsInf/Tp`，CCM014 不携带 `NtInf/Cnts`；
     * 页面误传时返回稳定载荷错误码，避免把字段静默忽略。
     *
     * @param value 页面提交的退出原因或状态类型。
     * @param message 拒绝请求时返回的中文说明。
     */
    private void requireBlank(String value, String message) {
        if (!isBlank(value)) {
            throw new BusinessValidationException(
                "PUBLIC_CONTROL_PAYLOAD_MISMATCH",
                message
            );
        }
    }

    /**
     * 解析必填 ISO 日期并返回领域日期。
     *
     * <p>实现要点：空值或格式错误都抛出调用方指定的稳定错误码；成功时返回 LocalDate，
     * 不使用系统默认时区做二次转换。
     *
     * @param value 页面提交的日期文本。
     * @param code 校验失败时的错误码。
     * @param message 校验失败时的中文说明。
     *
     * @return 返回解析后的日期。
     */
    private LocalDate requireDate(String value, String code, String message) {
        String text = trim(value);
        if (text.isEmpty()) {
            throw new BusinessValidationException(code, message);
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException exception) {
            throw new BusinessValidationException(code, message);
        }
    }

    /**
     * 校验必填枚举并返回原值。
     *
     * <p>实现要点：空值或不在允许集合内都抛出调用方指定的稳定错误码；
     * 不做大小写转换，避免页面悄悄提交非规范码值。
     *
     * @param value 页面提交的枚举值。
     * @param code 校验失败时的错误码。
     * @param message 校验失败时的中文说明。
     * @param allowed 允许的枚举值集合。
     *
     * @return 返回命中的枚举值。
     */
    private String requireEnum(
        String value,
        String code,
        String message,
        String[] allowed
    ) {
        String text = trim(value);
        for (String candidate : allowed) {
            if (candidate.equals(text)) {
                return text;
            }
        }
        throw new BusinessValidationException(code, message);
    }

    /**
     * 按 `CmonDtTp` 校验 `CmonDtVal` 的格式。
     *
     * <p>实现要点：CT00 按 `yyyy-MM-dd` 解析日期，CT02/CT03 按十进制数解析（允许负数），
     * CT04 按 `HH:mm:ss` 解析时间；CT01 和未识别类型不额外限制。避免生成结构合法但语义
     * 非法的公共数据变更通知。
     *
     * @param dataType 公共数据类型。
     * @param dataValue 公共数据值。
     */
    private void requireTypedValue(String dataType, String dataValue) {
        try {
            if ("CT00".equals(dataType)) {
                LocalDate.parse(dataValue);
            } else if ("CT02".equals(dataType)) {
                if (!dataValue.matches("^[0-9]+(\\.[0-9]{1,2})?$")) {
                    throw new IllegalArgumentException("CT02 must be non-negative amount with at most 2 decimals");
                }
                new BigDecimal(dataValue);
            } else if ("CT03".equals(dataType)) {
                if (!dataValue.matches("^-?[0-9]+(\\.[0-9]+)?$")) {
                    throw new IllegalArgumentException("CT03 must be plain decimal number");
                }
                new BigDecimal(dataValue);
            } else if ("CT04".equals(dataType)) {
                LocalTime.parse(dataValue);
            }
        } catch (RuntimeException exception) {
            throw new BusinessValidationException(
                "COMMON_DATA_VALUE_INVALID",
                "公共数据类型 " + dataType + " 与数据值格式不匹配：" + dataValue
            );
        }
    }

    /**
     * 校验必填文本长度并返回去空白后的值。
     *
     * <p>实现要点：空值、超长值都抛出调用方指定的错误码；长度按字符数计算，
     * 与 XSD 的 maxLength 语义保持一致。
     *
     * @param value 页面提交的文本。
     * @param maxLength 允许的最大字符数。
     * @param code 校验失败时的错误码。
     * @param message 校验失败时的中文说明。
     *
     * @return 返回去空白后的文本。
     */
    private String requireLength(
        String value,
        int maxLength,
        String code,
        String message
    ) {
        String text = trim(value);
        if (text.isEmpty() || text.length() > maxLength) {
            throw new BusinessValidationException(code, message);
        }
        return text;
    }

    /**
     * 把目标渠道映射为前端展示的逻辑方向。
     *
     * <p>实现要点：机构 A 使用 EX_TO_A，机构 B 使用 EX_TO_B，其余内部/外部渠道使用
     * EX_TO_EXT；逻辑方向只用于查询展示，不改变传输头方向 D。
     *
     * @param targetChannel 目标渠道代码。
     *
     * @return 返回逻辑方向代码。
     */
    private String logicalDirection(String targetChannel) {
        if (properties.isParticipantAChannel(targetChannel)) {
            return "EX_TO_A";
        }
        if (targetChannel.equals(properties.getParticipantB().getChannelCode())) {
            return "EX_TO_B";
        }
        return "EX_TO_EXT";
    }

    /**
     * 向目标渠道集合加入一个数据库渠道。
     *
     * <p>实现要点：以渠道代码为键去重；内部标记直接使用运行配置判断，
     * 渠道类别和状态保留数据库原值，供页面展示；CCM014 状态按渠道代码合并。
     *
     * @param targets 已收集的目标渠道。
     * @param channelCode 6 位业务办理渠道代码。
     * @param channelName 页面展示的渠道名称。
     * @param channelType 渠道类别代码或类型。
     * @param channelStatus 渠道状态代码。
     * @param memSysStatus 已登记的运行状态：`FA00`、`FA01` 或空。
     * @param participantCode 渠道可用于报文标识号的 9 位机构参与者代码，可为空。
     */
    private void addTarget(
        Map<String, PublicControlTarget> targets,
        String channelCode,
        String channelName,
        String channelType,
        String channelStatus,
        String memSysStatus,
        String participantCode,
        List<PublicControlBranchOption> participants
    ) {
        if (targets.containsKey(channelCode)) {
            return;
        }
        PublicControlTarget target = new PublicControlTarget();
        target.setChannelCode(channelCode);
        target.setParticipantCode(participantCode);
        target.setParticipants(
            participants == null
                ? Collections.<PublicControlBranchOption>emptyList()
                : participants
        );
        target.setChannelName(isBlank(channelName) ? channelCode : channelName);
        target.setChannelType(isBlank(channelType) ? "BANK" : channelType);
        target.setChannelStatus(channelStatus);
        target.setMemSysStatus(memSysStatus);
        target.setSessionStatus(
            channelSessionService.sessionStatusOf(channelCode)
        );
        target.setInternal(properties.isInternalSimulatedTarget(channelCode));
        targets.put(channelCode, target);
    }

    /**
     * 向目标渠道集合加入一个配置中的参与机构。
     *
     * <p>实现要点：配置渠道可能尚未写入业务渠道主数据，因此名称取配置名称、
     * 类别回退 BANK、状态固定 ST01；票交所和空渠道不加入；运行状态按渠道代码合并。
     *
     * @param targets 已收集的目标渠道。
     * @param participant 配置中的参与机构。
     * @param operatingStatuses 已登记的渠道运行状态，键为渠道代码。
     * @param channelParticipants 各渠道下已汇总的有效机构参与者列表。
     */
    private void addConfiguredTarget(
        Map<String, PublicControlTarget> targets,
        SimulatorProperties.Participant participant,
        Map<String, String> operatingStatuses,
        Map<String, List<PublicControlBranchOption>> channelParticipants
    ) {
        if (participant == null) {
            return;
        }
        String channelCode = trim(participant.getChannelCode());
        if (isBlank(channelCode)
            || channelCode.equals(properties.getExchangeChannelCode())) {
            return;
        }
        List<PublicControlBranchOption> participants = channelParticipants.get(channelCode);
        if ((participants == null || participants.isEmpty())
            && !isBlank(participant.getParticipantCode())) {
            String code = trim(participant.getParticipantCode());
            String name = isBlank(participant.getName()) ? code : participant.getName().trim();
            participants = Collections.singletonList(
                new PublicControlBranchOption(code, name)
            );
        }
        addTarget(
            targets,
            channelCode,
            participant.getName(),
            "BANK",
            "ST01",
            operatingStatuses.get(channelCode),
            participant.getParticipantCode(),
            participants
        );
    }

    /**
     * 把渠道主数据状态规范为 ST01/ST02。
     *
     * <p>实现要点：ACTIVE 和 ST01 视为有效，其他值视为停用；该规范化只用于页面展示，
     * 不改变数据库中的原始状态。
     *
     * @param status 渠道主数据状态。
     *
     * @return 返回 ST01 或 ST02。
     */
    private String normalizedStatus(String status) {
        return isActiveStatus(status) ? "ST01" : "ST02";
    }

    /**
     * 判断渠道状态是否有效。
     *
     * <p>实现要点：兼容历史数据中的 ACTIVE 和规范代码 ST01；空值和其它值均视为无效。
     *
     * @param status 待判断的渠道状态代码。
     *
     * @return 有效返回 true。
     */
    private boolean isActiveStatus(String status) {
        return "ACTIVE".equals(status) || "ST01".equals(status);
    }

    /**
     * 判断字符串是否为空白。
     *
     * <p>实现要点：null、空串和仅含空格的字符串都视为空白，避免页面空字段进入报文。
     *
     * @param value 待判断字符串。
     *
     * @return 空白返回 true。
     */
    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    /**
     * 去除字符串首尾空白，空值转为空串。
     *
     * <p>实现要点：统一处理 null，避免调用方在每处重复判空；不改变字符串内部空格。
     *
     * @param value 待处理字符串。
     *
     * @return 返回去空白后的字符串。
     */
    private String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
