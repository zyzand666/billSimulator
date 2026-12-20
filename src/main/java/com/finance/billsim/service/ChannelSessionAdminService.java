package com.finance.billsim.service;

import com.finance.billsim.config.InboundValidationPolicy;
import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.BusinessEntityEventRecord;
import com.finance.billsim.domain.ChannelCertificateRecord;
import com.finance.billsim.domain.ChannelOperatingStatusRecord;
import com.finance.billsim.domain.ChannelSessionEventRecord;
import com.finance.billsim.domain.ChannelSessionRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PublicControlExtensionInfo;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.ChannelCertificateMapper;
import com.finance.billsim.persistence.mapper.ChannelOperatingStatusMapper;
import com.finance.billsim.persistence.mapper.ChannelSessionMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.PublicControlXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.web.ChannelSessionActionRequest;
import com.finance.billsim.web.PublicControlExtensionRequest;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * 渠道会话管理端查询和 CCM005 上行构造。
 *
 * <p><b>职责契约：</b>业务边界：本类把页面选择的渠道和登录/退出动作组装为标准 CCM005，
 * 交给统一入站流程；会话状态、CCM006 和投递结果由 {@link ChannelSessionService} 负责。
 * <p><b>结构说明：</b>核心协作者包括会话 Mapper、报文 Mapper、渠道主数据、公共控制目标列表、
 * XML 组装器、报文头工厂和统一入站服务；不直接写会话表。
 * <p><b>关键不变量：</b>页面不得传入报文标识或 XML；CCM005 必须由目标渠道自己的 6 位渠道代码发送；
 * 会话列表对未登录过的渠道返回 `LOGGED_OUT`，不得伪造登录状态。
 */
@Service
public class ChannelSessionAdminService {
    private static final String CCM005 = "CCM.005.002";
    private static final String LOGIN = "TM00";
    private static final String LOGOUT = "TM01";
    private static final String DEFAULT_PARTICIPANT = "000000000";
    private static final int MIN_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_EXTENSION_NAME_LENGTH = 150;
    private static final int MAX_EXTENSION_VALUE_LENGTH = 2000;

    private final ChannelSessionMapper sessionMapper;
    private final MessageMapper messageMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final ChannelOperatingStatusMapper operatingStatusMapper;
    private final ChannelCertificateMapper certificateMapper;
    private final SecurityKeyService securityKeyService;
    private final InboundValidationPolicy validationPolicy;
    private final PublicControlMessageService publicControlMessageService;
    private final PublicControlXmlWriter xmlWriter;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final InboundMessageService inboundMessageService;
    private final SimulatorProperties properties;
    private final Clock clock;

    /**
     * 构造会话管理服务并保存运行期协作者。
     *
     * <p>实现要点：只保存依赖引用，构造过程不读取数据库。
     *
     * @param sessionMapper 会话持久化接口。
     * @param messageMapper 报文查询接口。
     * @param subjectMapper 业务渠道和机构参与者主数据接口。
     * @param operatingStatusMapper CCM014 渠道运行状态查询接口。
     * @param certificateMapper CCM013 渠道数字证书查询接口。
     * @param securityKeyService PKM 公钥登记查询服务。
     * @param validationPolicy 入站校验与门禁策略配置。
     * @param publicControlMessageService 公共控制目标渠道列表服务。
     * @param xmlWriter 公共控制 XML 组装器。
     * @param messageIdService 报文标识号生成组件。
     * @param headerFactory 191 字节报文头工厂。
     * @param headerCodec 报文头编解码器。
     * @param inboundMessageService 统一入站处理服务。
     * @param properties 仿真器运行配置。
     * @param clock 统一业务时钟。
     */
    public ChannelSessionAdminService(
        ChannelSessionMapper sessionMapper,
        MessageMapper messageMapper,
        BusinessSubjectMapper subjectMapper,
        ChannelOperatingStatusMapper operatingStatusMapper,
        ChannelCertificateMapper certificateMapper,
        SecurityKeyService securityKeyService,
        InboundValidationPolicy validationPolicy,
        PublicControlMessageService publicControlMessageService,
        PublicControlXmlWriter xmlWriter,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        InboundMessageService inboundMessageService,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.subjectMapper = subjectMapper;
        this.operatingStatusMapper = operatingStatusMapper;
        this.certificateMapper = certificateMapper;
        this.securityKeyService = securityKeyService;
        this.validationPolicy = validationPolicy;
        this.publicControlMessageService = publicControlMessageService;
        this.xmlWriter = xmlWriter;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.inboundMessageService = inboundMessageService;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 查询渠道会话列表，并合并公共控制可选目标渠道。
     *
     * <p>实现要点：先读取全部会话，再按公共控制目标列表生成展示行；未登录过的渠道显示
     * `LOGGED_OUT`，已登录但已不在主数据中的渠道追加到末尾，避免历史会话丢失。
     *
     * @param status 会话状态筛选，空值表示全部。
     * @param keyword 渠道代码或名称关键字，空值表示全部。
     *
     * @return 返回按渠道代码排序的会话视图列表。
     */
    public List<ChannelSessionView> list(String status, String keyword) {
        Map<String, ChannelSessionRecord> sessions =
            new LinkedHashMap<String, ChannelSessionRecord>();
        for (ChannelSessionRecord session : sessionMapper.findAll()) {
            sessions.put(session.getChannelCode(), session);
        }
        List<ChannelSessionView> views = new ArrayList<ChannelSessionView>();
        for (PublicControlTarget target : publicControlMessageService.targets()) {
            ChannelSessionRecord session = sessions.remove(target.getChannelCode());
            views.add(toView(target, session));
        }
        for (ChannelSessionRecord session : sessions.values()) {
            views.add(toView(null, session));
        }
        String normalizedStatus = trimToNull(status);
        String normalizedKeyword = trimToNull(keyword);
        List<ChannelSessionView> filtered = new ArrayList<ChannelSessionView>();
        for (ChannelSessionView view : views) {
            if (normalizedStatus != null
                && !normalizedStatus.equals(view.getSessionStatus())) {
                continue;
            }
            if (normalizedKeyword != null
                && !contains(view.getChannelCode(), normalizedKeyword)
                && !contains(view.getChannelName(), normalizedKeyword)) {
                continue;
            }
            filtered.add(view);
        }
        filtered.sort((left, right) ->
            left.getChannelCode().compareTo(right.getChannelCode()));
        return filtered;
    }

    /**
     * 查询单个渠道的会话视图。
     *
     * <p>实现要点：优先匹配公共控制目标获取渠道名称；没有主数据时仍返回会话行。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 返回渠道会话视图；渠道从未登录且不在目标列表时返回只有渠道代码的默认视图。
     */
    public ChannelSessionView detail(String channelCode) {
        String channel = requireChannel(channelCode);
        PublicControlTarget target = findTarget(channel);
        ChannelSessionRecord session = sessionMapper.findByChannel(channel);
        if (target == null && session == null) {
            ChannelSessionView view = new ChannelSessionView();
            view.setChannelCode(channel);
            view.setChannelName("未登记渠道 " + channel);
            return view;
        }
        return toView(target, session);
    }

    /**
     * 汇总同一渠道的 MEM 主数据、会话和 CCM014 运行状态及来源。
     *
     * <p>实现要点：先校验渠道主数据，再分别查询三类状态和对应来源报文。
     *
     * @param channelCode 六位业务办理渠道代码。
     * @return 渠道诊断数据，主数据不存在时为空。
     */
    public Map<String, Object> diagnostics(String channelCode) {
        String code = requireChannel(channelCode);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        BusinessChannelRecord channel = subjectMapper.findChannel(code);
        if (channel == null) {
            return result;
        }
        ChannelSessionView session = detail(code);
        BusinessEntityEventRecord masterChange = subjectMapper.findLatestChannelChange(code);
        ChannelSessionEventRecord forcedLogout = "FORCED_OUT".equals(session.getSessionStatus())
            ? sessionMapper.findLatestForcedLogout(code) : null;
        ChannelOperatingStatusRecord operatingStatus = operatingStatusMapper.findByChannel(code);
        result.put("channel", channel);
        result.put("masterDataChange", masterChange);
        result.put("session", session);
        result.put("operatingStatus", operatingStatus);
        Map<String, Long> sources = new LinkedHashMap<String, Long>();
        if (masterChange != null) {
            putAvailableSource(sources, "mem001", masterChange.getMessageInstanceId());
        }
        if (forcedLogout != null) {
            putAvailableSource(sources, "ccm007", forcedLogout.getRequestInstanceId());
        } else if (!"FORCED_OUT".equals(session.getSessionStatus())) {
            putAvailableSource(sources, "ccm005", session.getLastRequestInstanceId());
            putAvailableSource(sources, "ccm006", session.getLastResponseInstanceId());
        }
        if (operatingStatus != null) {
            putAvailableSource(sources, "ccm014", operatingStatus.getLastMessageInstanceId());
        }
        result.put("sources", sources);
        return result;
    }

    /**
     * 汇总全部业务渠道的五维联调就绪状态（主数据、证书、会话、PKM 公钥、CCM014 运行态）及当前门禁开关。
     *
     * <p>实现要点：一次性读取全量渠道主数据、会话、证书和运行状态，在内存中按渠道代码组装只读视图，
     * 供业务主体页的渠道健康矩阵和企业准入体检横幅使用。
     *
     * @return 返回包含 `gates` 与 `channels` 映射的就绪度视图。
     */
    public Map<String, Object> readiness() {
        Map<String, Boolean> gates = new LinkedHashMap<String, Boolean>();
        gates.put(
            "requireCertificateBinding",
            validationPolicy.isRequireCertificateBinding()
        );
        gates.put("requireLogin", validationPolicy.isRequireLogin());
        gates.put(
            "requirePkmRegistration",
            validationPolicy.isRequirePkmRegistration()
        );
        gates.put(
            "validateReportedEnterprise",
            validationPolicy.isValidateReportedEnterprise()
        );
        gates.put(
            "verifyInboundSignature",
            validationPolicy.isVerifyInboundSignature()
        );

        Map<String, ChannelSessionRecord> sessions =
            new LinkedHashMap<String, ChannelSessionRecord>();
        for (ChannelSessionRecord session : sessionMapper.findAll()) {
            sessions.put(session.getChannelCode(), session);
        }

        Set<String> activeCertChannels = new HashSet<String>();
        for (ChannelCertificateRecord cert : certificateMapper.findAll()) {
            if ("ACTIVE".equals(cert.getCertificateStatus())
                && cert.getChannelCode() != null) {
                activeCertChannels.add(cert.getChannelCode());
            }
        }

        Map<String, ChannelOperatingStatusRecord> operatingByChannel =
            new LinkedHashMap<String, ChannelOperatingStatusRecord>();
        for (ChannelOperatingStatusRecord op : operatingStatusMapper.findAll()) {
            if (op.getChannelCode() != null) {
                operatingByChannel.put(op.getChannelCode(), op);
            }
        }

        Map<String, Map<String, Object>> channels =
            new LinkedHashMap<String, Map<String, Object>>();
        for (BusinessChannelRecord channel : subjectMapper.findChannels()) {
            String code = channel.getChannelCode();
            if (code == null || "000000".equals(code)) {
                continue;
            }
            ChannelSessionRecord session = sessions.get(code);
            ChannelOperatingStatusRecord operating = operatingByChannel.get(code);
            String opStatus = operating == null
                ? "FA01"
                : operating.getMemSysStatus();
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("channelCode", code);
            item.put("channelName", channel.getChannelName());
            item.put("channelStatus", channel.getChannelStatus());
            item.put("certBound", activeCertChannels.contains(code));
            item.put(
                "sessionStatus",
                session == null ? "LOGGED_OUT" : session.getSessionStatus()
            );
            item.put("pkmRegistered", securityKeyService.hasChannelKey(code));
            item.put("operatingStatus", opStatus);
            item.put("operatingFault", "FA00".equals(opStatus));
            channels.put(code, item);
        }

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("gates", gates);
        result.put("channels", channels);
        return result;
    }

    /**
     * 仅将仍可查询的报文实例加入诊断来源。
     *
     * <p>实现要点：存在实例标识时查询报文，确认仍保留后再添加入口。
     *
     * @param sources 按报文种类组织的来源实例号。
     * @param name 诊断来源的报文种类。
     * @param messageId 关联报文的实例主键。
     */
    private void putAvailableSource(Map<String, Long> sources, String name, Long messageId) {
        if (messageId != null && messageMapper.findById(messageId) != null) {
            sources.put(name, messageId);
        }
    }

    /**
     * 分页查询指定渠道的会话事件。
     *
     * <p>实现要点：页码从 0 开始，页大小规范化为 20—100；总数和列表使用同一渠道条件。
     *
     * @param channelCode 6 位业务办理渠道代码。
     * @param page 页码，从 0 开始。
     * @param size 每页条数，服务端规范化为 20—100。
     *
     * @return 返回当前页事件和总数。
     */
    public ChannelSessionEventPage events(String channelCode, int page, int size) {
        String channel = requireChannel(channelCode);
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(size, MIN_PAGE_SIZE), MAX_PAGE_SIZE);
        long total = sessionMapper.countEvents(channel);
        List<ChannelSessionEventRecord> events = total == 0
            ? new ArrayList<ChannelSessionEventRecord>()
            : sessionMapper.findEvents(channel, safePage * safeSize, safeSize);
        return new ChannelSessionEventPage(events, total, safePage, safeSize);
    }

    /**
     * 构造并提交一条登录 CCM005。
     *
     * <p>实现要点：只接受页面渠道代码，由后端生成 33 位报文标识、报文头和 XML，再走统一入站。
     *
     * @param request 页面请求，至少包含 6 位渠道代码。
     *
     * @return 返回统一入站结果和 CCM006 摘要。
     */
    public ChannelSessionActionResult login(ChannelSessionActionRequest request) {
        return submit(request, LOGIN);
    }

    /**
     * 构造并提交一条退出 CCM005。
     *
     * <p>实现要点：与登录共用报文结构，只把 `TpMk` 改为 `TM01`；重复退出按幂等成功处理。
     *
     * @param request 页面请求，至少包含 6 位渠道代码。
     *
     * @return 返回统一入站结果和 CCM006 摘要。
     */
    public ChannelSessionActionResult logout(ChannelSessionActionRequest request) {
        return submit(request, LOGOUT);
    }

    /**
     * 按动作类型构造 CCM005 并调用统一入站。
     *
     * <p>实现要点：先解析渠道对应的 9 位机构参与者用于 33 位报文标识，再组装 XML 和报文头；
     * 入站成功后回读会话和最近 CCM006，组装页面结果。
     *
     * @param request 页面请求，包含 6 位渠道代码。
     * @param actionType TM00 登录或 TM01 退出。
     *
     * @return 返回统一入站结果和 CCM006 摘要。
     */
    private ChannelSessionActionResult submit(
        ChannelSessionActionRequest request,
        String actionType
    ) {
        if (request == null) {
            throw new BusinessValidationException(
                "SESSION_REQUEST_REQUIRED",
                "渠道会话请求不能为空"
            );
        }
        String channelCode = requireChannel(request.getChannelCode());
        List<PublicControlExtensionInfo> extensions =
            normalizeExtensions(request.getExtensions());
        // CCM005 是渠道级报文，报文标识号第 7—15 位按概述分册固定为 000000000。
        String messageId = messageIdService.nextChannelMessageId(
            channelCode,
            DEFAULT_PARTICIPANT
        );
        LocalDateTime createdAt = LocalDateTime.now(clock);
        String xml = xmlWriter.ccm005Up(messageId, createdAt, actionType, extensions);
        TransportHeader header = headerFactory.outgoing(
            CCM005,
            messageId,
            channelCode,
            properties.getExchangeChannelCode(),
            channelCode,
            properties.getExchangeChannelCode(),
            "U"
        );
        InboundResult inboundResult = inboundMessageService.handle(
            headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8))
        );
        ChannelSessionRecord session = sessionMapper.findByChannel(channelCode);
        boolean completed = "COMPLETED".equals(inboundResult.getStatus());
        MessageRecord response = null;
        if (completed
            && session != null
            && session.getLastResponseInstanceId() != null) {
            response = messageMapper.findById(session.getLastResponseInstanceId());
        } else if (!completed && inboundResult.getTraceId() != null) {
            for (MessageRecord related : messageMapper.findByCorrelationId(inboundResult.getTraceId())) {
                if ("CCM.006.002".equals(related.getMessageCode())) {
                    response = related;
                    break;
                }
            }
        }
        String responseCode = response != null
            ? response.getProcessingResultCode()
            : null;
        String responseMessage = completed
            ? (session == null ? null : session.getLastResponseMessage())
            : inboundResult.getResultMessage();
        if (response != null && (responseCode == null || !completed)) {
            com.finance.billsim.domain.MessagePayloadRecord payload =
                messageMapper.findPayload(response.getId());
            if (payload != null && payload.getRawXml() != null) {
                String xmlBody = payload.getRawXml();
                if (responseCode == null) {
                    responseCode = extractTagValue(xmlBody, "PrcCd");
                }
                if (!completed) {
                    String prcMsg = extractTagValue(xmlBody, "PrcMsg");
                    if (prcMsg != null && !prcMsg.isEmpty()) {
                        responseMessage = prcMsg;
                    }
                }
            }
        }
        if (responseCode == null && !completed) {
            responseCode = inboundResult.getStatus();
        }
        return new ChannelSessionActionResult(
            channelCode,
            session == null ? "LOGGED_OUT" : session.getSessionStatus(),
            inboundResult.getMessageInstanceId(),
            inboundResult.getTraceId(),
            inboundResult.getMessageCode(),
            inboundResult.getStatus(),
            inboundResult.getResultMessage(),
            messageId,
            response == null ? null : response.getMessageId(),
            response == null ? null : response.getId(),
            responseCode,
            responseMessage,
            deliveryMode(response),
            response == null ? null : response.getSendStatus()
        );
    }

    private String extractTagValue(String xml, String tag) {
        if (xml == null || tag == null) {
            return null;
        }
        String open = "<" + tag + ">";
        String close = "</" + tag + ">";
        int start = xml.indexOf(open);
        if (start < 0) {
            return null;
        }
        int contentStart = start + open.length();
        int end = xml.indexOf(close, contentStart);
        if (end < 0) {
            return null;
        }
        return xml.substring(contentStart, end)
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&amp;", "&")
            .trim();
    }

    /**
     * 校验并规范化 CCM005 可选扩展属性列表（ExtInfs/ExtInf）。
     *
     * <p>实现要点：按 up/CCM.005.002 XSD 校验属性名 1—150 字、属性值 1—2000 字且两者成对非空，最多 100 项。
     *
     * @param requests 页面传入的扩展属性列表，可为空。
     * @return 规范化后的扩展属性列表。
     */
    private List<PublicControlExtensionInfo> normalizeExtensions(
        List<PublicControlExtensionRequest> requests
    ) {
        List<PublicControlExtensionInfo> result = new ArrayList<PublicControlExtensionInfo>();
        if (requests == null || requests.isEmpty()) {
            return result;
        }
        if (requests.size() > 100) {
            throw new BusinessValidationException(
                "EXTENSION_LIMIT_EXCEEDED",
                "扩展信息最多填写 100 项"
            );
        }
        for (PublicControlExtensionRequest row : requests) {
            if (row == null) {
                continue;
            }
            String name = trimToNull(row.getName());
            String value = trimToNull(row.getValue());
            if (name == null || value == null) {
                throw new BusinessValidationException(
                    "EXTENSION_INVALID",
                    "扩展信息的属性名和属性值都必须填写"
                );
            }
            if (name.length() > MAX_EXTENSION_NAME_LENGTH) {
                throw new BusinessValidationException(
                    "EXTENSION_NAME_TOO_LONG",
                    "扩展属性名长度不能超过 " + MAX_EXTENSION_NAME_LENGTH + " 字"
                );
            }
            if (value.length() > MAX_EXTENSION_VALUE_LENGTH) {
                throw new BusinessValidationException(
                    "EXTENSION_VALUE_TOO_LONG",
                    "扩展属性值长度不能超过 " + MAX_EXTENSION_VALUE_LENGTH + " 字"
                );
            }
            PublicControlExtensionInfo info = new PublicControlExtensionInfo();
            info.setName(name);
            info.setValue(value);
            result.add(info);
        }
        return result;
    }

    /**
     * 把目标渠道和会话行转换为页面视图。
     *
     * <p>实现要点：目标渠道提供名称、类别、状态和内部标记；没有会话时状态固定 `LOGGED_OUT`。
     *
     * @param target 公共控制目标渠道，可为空。
     * @param session 会话记录，可为空。
     *
     * @return 返回页面视图。
     */
    private ChannelSessionView toView(
        PublicControlTarget target,
        ChannelSessionRecord session
    ) {
        ChannelSessionView view = new ChannelSessionView();
        String channelCode = target != null
            ? target.getChannelCode()
            : session.getChannelCode();
        view.setChannelCode(channelCode);
        view.setChannelName(target != null
            ? target.getChannelName()
            : "未登记渠道 " + channelCode);
        view.setChannelType(target == null ? null : target.getChannelType());
        view.setChannelStatus(target == null ? null : target.getChannelStatus());
        view.setInternal(target != null && target.isInternal());
        view.setSessionStatus("LOGGED_OUT");
        if (session == null) {
            return view;
        }
        view.setHasSession(true);
        view.setParticipantCode(session.getParticipantCode());
        view.setSessionStatus(session.getSessionStatus());
        view.setLastAction(session.getLastAction());
        view.setLastRequestMessageId(session.getLastRequestMessageId());
        view.setLastRequestInstanceId(session.getLastRequestInstanceId());
        view.setLastRequestAt(session.getLastRequestAt());
        view.setLastResponseMessageId(session.getLastResponseMessageId());
        view.setLastResponseInstanceId(session.getLastResponseInstanceId());
        view.setLastResponseCode(session.getLastResponseCode());
        view.setLastResponseMessage(session.getLastResponseMessage());
        view.setLoginAt(session.getLoginAt());
        view.setLogoutAt(session.getLogoutAt());
        view.setForcedOutAt(session.getForcedOutAt());
        view.setSystemDate(session.getSystemDate());
        view.setSystemStatus(session.getSystemStatus());
        view.setUpdatedAt(session.getUpdatedAt());
        return view;
    }

    /**
     * 从公共控制目标列表查找渠道。
     *
     * <p>实现要点：按 6 位渠道代码精确匹配，找不到返回 null。
     *
     * @param channelCode 6 位渠道代码。
     *
     * @return 返回匹配的目标渠道或 null。
     */
    private PublicControlTarget findTarget(String channelCode) {
        for (PublicControlTarget target : publicControlMessageService.targets()) {
            if (channelCode.equals(target.getChannelCode())) {
                return target;
            }
        }
        return null;
    }

    /**
     * 校验渠道代码为 6 位数字且不是票交所。
     *
     * <p>实现要点：空值、非 6 位数字和 000000 都拒绝，避免把票交所自身作为登录渠道。
     *
     * @param value 页面或路径传入的渠道代码。
     *
     * @return 返回规范化后的 6 位渠道代码。
     */
    private String requireChannel(String value) {
        String channelCode = trimToNull(value);
        if (channelCode == null
            || !channelCode.matches("[0-9]{6}")
            || channelCode.equals(properties.getExchangeChannelCode())) {
            throw new BusinessValidationException(
                "SESSION_CHANNEL_INVALID",
                "渠道代码必须为 6 位数字且不能是票交所"
            );
        }
        return channelCode;
    }

    /**
     * 判断响应报文的投递模式。
     *
     * <p>实现要点：`NOT_REQUIRED` 视为内部本机记录，其余非空发送状态视为真实下行。
     *
     * @param response 已生成的 CCM006 报文，可为空。
     *
     * @return 返回 INTERNAL、DOWNLINK 或 UNKNOWN。
     */
    private String deliveryMode(MessageRecord response) {
        if (response == null) {
            return "UNKNOWN";
        }
        return "NOT_REQUIRED".equals(response.getSendStatus())
            ? "INTERNAL"
            : "DOWNLINK";
    }

    /**
     * 判断文本是否包含关键字，忽略大小写。
     *
     * <p>实现要点：空文本返回 false；关键字统一转小写后做包含判断。
     *
     * @param text 待搜索文本。
     * @param keyword 已去空白的关键字。
     *
     * @return 包含返回 true。
     */
    private boolean contains(String text, String keyword) {
        return text != null
            && text.toLowerCase().contains(keyword.toLowerCase());
    }

    /**
     * 去除首尾空白并把空串转为 null。
     *
     * <p>实现要点：统一处理 null 和空白，避免把空字符串当作查询条件。
     *
     * @param value 待处理字符串。
     *
     * @return 返回处理后的字符串或 null。
     */
    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String text = value.trim();
        return text.isEmpty() ? null : text;
    }
}
