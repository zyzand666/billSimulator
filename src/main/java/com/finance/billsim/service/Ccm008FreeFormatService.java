package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.OutboxRecord;
import com.finance.billsim.domain.PublicControlExtensionInfo;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.PublicControlXmlWriter;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * CCM.008.002 自由格式信息报文的入站校验、确认和点对点转发。
 *
 * <p><b>职责契约：</b>业务边界：本类按公共控制分册 5.8 和 8.3 校验发起方、接收方、
 * 正文、附件和扩展属性，向发起方返回 `CIM.001.002`，并在接收方不是票交所时转发一条
 * 新的 CCM008；不负责登录门禁、故障门禁和协议层 XSD 校验。
 * <p><b>结构说明：</b>核心协作者包括公共控制 XML 组装器、通用确认组装器、报文留痕、
 * 报文标识号、Outbox、参与者主数据和渠道运行状态；入口为 {@code handle}。
 * <p><b>关键不变量：</b>参与者只能发点对点报文，广播 `999999` 必须拒绝；发起方渠道必须与
 * 报文头发送方一致；有附件时扩展名必填且只能取规定值；内部目标不创建 HTTP Outbox；
 * 业务校验失败也必须生成失败确认并保留原上行报文，不能静默丢弃。
 */
@Service
public class Ccm008FreeFormatService {
    private static final String CCM008 = "CCM.008.002";
    private static final String CIM001 = "CIM.001.002";
    private static final String BROADCAST_CHANNEL = "999999";
    private static final String EXCHANGE_PARTICIPANT = "000000000";
    private static final String BROADCAST_PARTICIPANT = "999999999";
    private static final String PLATFORM_PARTICIPANT = "0";
    private static final int UPLINK_ATTACHMENT_MAX_LENGTH = 2000000;
    private static final int MAX_CONTENT_LENGTH = 1000;
    private static final int MAX_EXTENSION_NAME_LENGTH = 150;
    private static final int MAX_CONFIRM_MESSAGE_LENGTH = 240;
    private static final Set<String> ALLOWED_FILE_SUFFIXES =
        Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "jpg", "jpeg", "png", "gif", "bmp", "xls", "xlsx", "et",
            "doc", "docx", "wps", "ppt", "pps", "dps", "pdf", "zip", "rar"
        )));

    private final PublicControlXmlWriter xmlWriter;
    private final SimulatorXmlWriter simulatorXmlWriter;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final OutboxService outboxService;
    private final TransportHeaderFactory headerFactory;
    private final MessageMapper messageMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final ChannelOperatingStatusService operatingStatusService;
    private final SimulatorProperties properties;
    private final DownlinkEndpointPolicy endpointPolicy;
    private final Clock clock;

    /**
     * 构造自由格式信息处理服务（测试兼容重载，未注入运行时路由策略时回退读取启动配置）。
     */
    public Ccm008FreeFormatService(
        PublicControlXmlWriter xmlWriter,
        SimulatorXmlWriter simulatorXmlWriter,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        OutboxService outboxService,
        TransportHeaderFactory headerFactory,
        MessageMapper messageMapper,
        BusinessSubjectMapper subjectMapper,
        ChannelOperatingStatusService operatingStatusService,
        SimulatorProperties properties,
        Clock clock
    ) {
        this(
            xmlWriter,
            simulatorXmlWriter,
            messageRecorder,
            messageIdService,
            outboxService,
            headerFactory,
            messageMapper,
            subjectMapper,
            operatingStatusService,
            properties,
            null,
            clock
        );
    }

    /**
     * 构造自由格式信息处理服务并保存运行期协作者。
     *
     * <p>实现要点：只保存 XML、报文、参与者、渠道状态、运行时路由策略和下行队列依赖，构造过程不读取数据库，
     * 也不生成报文。
     *
     * @param xmlWriter 公共控制 XML 组装器。
     * @param simulatorXmlWriter 通用确认报文组装器。
     * @param messageRecorder 报文和原始载荷留痕组件。
     * @param messageIdService 报文标识号生成组件。
     * @param outboxService 事务性下行队列组件。
     * @param headerFactory 191 字节报文头工厂。
     * @param messageMapper 报文状态更新接口。
     * @param subjectMapper 业务主体主数据查询接口。
     * @param operatingStatusService CCM014 渠道运行状态查询服务。
     * @param properties 仿真器运行配置。
     * @param endpointPolicy 运行时下行回调路由策略。
     * @param clock 统一业务时钟。
     */
    @org.springframework.beans.factory.annotation.Autowired
    public Ccm008FreeFormatService(
        PublicControlXmlWriter xmlWriter,
        SimulatorXmlWriter simulatorXmlWriter,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        OutboxService outboxService,
        TransportHeaderFactory headerFactory,
        MessageMapper messageMapper,
        BusinessSubjectMapper subjectMapper,
        ChannelOperatingStatusService operatingStatusService,
        SimulatorProperties properties,
        DownlinkEndpointPolicy endpointPolicy,
        Clock clock
    ) {
        this.xmlWriter = xmlWriter;
        this.simulatorXmlWriter = simulatorXmlWriter;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.outboxService = outboxService;
        this.headerFactory = headerFactory;
        this.messageMapper = messageMapper;
        this.subjectMapper = subjectMapper;
        this.operatingStatusService = operatingStatusService;
        this.properties = properties;
        this.endpointPolicy = endpointPolicy;
        this.clock = clock;
    }

    /**
     * 处理渠道上送的 CCM008，完成地址、正文、附件和扩展属性校验后确认并转发。
     *
     * <p>实现要点：先校验发起方与报文头一致、接收方不是广播且为有效参与者、正文非空、
     * 附件 Base64 和扩展名合法、接收方不处于故障状态；通过后向发起方返回成功 CIM001，
     * 接收方不是票交所时再生成下行 CCM008 并按内部/外部渠道路由。
     *
     * <p>失败语义：业务校验失败不抛出异常，而是生成失败 CIM001、把原报文标记为
     * `REJECTED` 并返回拒绝说明；只有下行地址缺失或队列登记失败等基础设施错误会中断事务。
     *
     * @param source 已留痕的 CCM008 上行报文。
     * @param request 已解析的自由格式字段。
     *
     * @return 返回处理结果说明，供报文处理状态和页面展示。
     */
    @Transactional
    public String handle(MessageRecord source, ParsedXmlMessage request) {
        String senderChannel;
        String receiverChannel;
        try {
            senderChannel = requireSender(source, request);
            receiverChannel = requireReceiver(request);
            requireContent(request);
            requireAttachment(request);
            requireExtensions(request);
            requireReceiverAvailable(receiverChannel);
        } catch (BusinessValidationException exception) {
            return reject(source, request, exception);
        }
        recordConfirmation(
            source,
            request,
            senderChannel,
            true,
            "自由格式信息已受理"
        );
        if (!receiverChannel.equals(properties.getExchangeChannelCode())) {
            recordForward(source, request, senderChannel, receiverChannel);
        }
        messageMapper.markProcessed(
            source.getId(),
            "COMPLETED",
            properties.getSuccessCode(),
            properties.getSuccessCode(),
            null
        );
        return receiverChannel.equals(properties.getExchangeChannelCode())
            ? "已受理自由格式信息"
            : "已受理并转发自由格式信息至 " + receiverChannel;
    }

    /**
     * 校验发起方渠道和参与者，返回可写入转发报文的发起方渠道。
     *
     * <p>实现要点：`Sndr/MbrId` 必须为 6 位数字并与报文头发送渠道一致，且不能是票交所；
     * `Sndr/BrId` 可缺省，填写时必须为 1—9 位数字；单个 `0` 是供应链平台/B2B 平台标识，
     * 其他值必须能在配置或业务主体主数据中找到同渠道的机构参与者，避免渠道借他人身份发送
     * 自由格式信息。
     *
     * @param source 已留痕的上行报文，提供报文头发送渠道。
     * @param request 已解析的自由格式字段。
     *
     * @return 返回通过校验的 6 位发起方渠道代码。
     */
    private String requireSender(MessageRecord source, ParsedXmlMessage request) {
        String xmlChannel = trim(request.getFreeFormatSenderChannelCode());
        if (!isSixDigits(xmlChannel)) {
            throw new BusinessValidationException(
                "FREE_FORMAT_SENDER_INVALID",
                "发起方业务办理渠道代码必须为 6 位数字"
            );
        }
        if (!xmlChannel.equals(trim(source.getSenderChannelCode()))) {
            throw new BusinessValidationException(
                "FREE_FORMAT_SENDER_MISMATCH",
                "自由格式报文发起方与报文头发送渠道不一致"
            );
        }
        if (xmlChannel.equals(properties.getExchangeChannelCode())) {
            throw new BusinessValidationException(
                "FREE_FORMAT_SENDER_INVALID",
                "票交所不能作为上行自由格式报文的发起方"
            );
        }
        String participant = trim(request.getFreeFormatSenderParticipantCode());
        if (participant != null) {
            if (!participant.matches("[0-9]{1,9}")) {
                throw new BusinessValidationException(
                    "FREE_FORMAT_SENDER_INVALID",
                    "发起方参与者代码必须为 1—9 位数字"
                );
            }
            if (EXCHANGE_PARTICIPANT.equals(participant)
                || BROADCAST_PARTICIPANT.equals(participant)) {
                throw new BusinessValidationException(
                    "FREE_FORMAT_SENDER_INVALID",
                    "发起方参与者代码不能使用票交所全 0 或全 9 广播标识"
                );
            }
            // 供应链平台/B2B 平台按规范填单个 0，不要求能匹配到机构参与者主数据。
            if (!PLATFORM_PARTICIPANT.equals(participant)) {
                requireParticipantPair(xmlChannel, participant, "发起方");
            }
        }
        return xmlChannel;
    }

    /**
     * 校验接收方地址并返回可写入转发报文的接收方渠道。
     *
     * <p>实现要点：接收渠道必须为 6 位数字；参与者只能点对点发送，因此 `999999` 一律拒绝；
     * 接收方为票交所时参与者代码只能缺省或 `000000000`；接收方为其他渠道时，单个 `0` 是平台
     * 标识，其他值必须与渠道成对存在，未填写参与者时至少要求渠道已登记。
     *
     * @param request 已解析的自由格式字段。
     *
     * @return 返回通过校验的 6 位接收方渠道代码。
     */
    private String requireReceiver(ParsedXmlMessage request) {
        String channel = trim(request.getFreeFormatReceiverChannelCode());
        if (!isSixDigits(channel)) {
            throw new BusinessValidationException(
                "FREE_FORMAT_RECEIVER_INVALID",
                "接收方业务办理渠道代码必须为 6 位数字"
            );
        }
        if (BROADCAST_CHANNEL.equals(channel)) {
            throw new BusinessValidationException(
                "BROADCAST_NOT_ALLOWED",
                "参与者只能发送点对点自由格式信息，广播只能由票交所发起"
            );
        }
        String participant = trim(request.getFreeFormatReceiverParticipantCode());
        if (participant != null && !participant.matches("[0-9]{1,9}")) {
            throw new BusinessValidationException(
                "FREE_FORMAT_RECEIVER_INVALID",
                "接收方参与者代码必须为 1—9 位数字"
            );
        }
        if (channel.equals(properties.getExchangeChannelCode())) {
            if (participant != null && !EXCHANGE_PARTICIPANT.equals(participant)) {
                throw new BusinessValidationException(
                    "FREE_FORMAT_RECEIVER_INVALID",
                    "接收方为票交所时参与者代码只能为 000000000"
                );
            }
            return channel;
        }
        if (PLATFORM_PARTICIPANT.equals(participant)) {
            requireKnownChannel(channel);
            return channel;
        }
        if (participant != null) {
            if (EXCHANGE_PARTICIPANT.equals(participant)
                || BROADCAST_PARTICIPANT.equals(participant)) {
                throw new BusinessValidationException(
                    "FREE_FORMAT_RECEIVER_INVALID",
                    "接收方为参与者时参与者代码不能使用全 0 或全 9 标识"
                );
            }
            requireParticipantPair(channel, participant, "接收方");
            return channel;
        }
        requireKnownChannel(channel);
        return channel;
    }

    /**
     * 校验正文非空且不超过 1000 字符。
     *
     * <p>实现要点：XSD 已限制 1—1000 字符，这里额外拒绝仅由空白组成的正文，
     * 避免转发一条没有实际联络内容的自由格式报文。
     *
     * @param request 已解析的自由格式字段。
     */
    private void requireContent(ParsedXmlMessage request) {
        String content = trim(request.getFreeFormatContent());
        if (content == null) {
            throw new BusinessValidationException(
                "FREE_FORMAT_CONTENT_INVALID",
                "自由格式正文不能为空"
            );
        }
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw new BusinessValidationException(
                "FREE_FORMAT_CONTENT_INVALID",
                "自由格式正文不能超过 1000 字符"
            );
        }
    }

    /**
     * 校验收到的附件长度、Base64 文本、文件扩展名必需性和扩展名白名单。
     *
     * <p>实现要点：先按上行 2,000,000 字符上限校验长度，再去除空白后按标准 Base64 解码；
     * 有附件时 `FileSuffix` 必填且只能取公共控制分册 5.8 规定的扩展名，大小写不敏感。
     * 没有附件时允许缺省扩展名，不额外推断文件类型。
     *
     * @param request 已解析的自由格式字段。
     */
    private void requireAttachment(ParsedXmlMessage request) {
        String attachment = request.getFreeFormatAttachment();
        String suffix = trim(request.getFreeFormatFileSuffix());
        if (attachment == null) {
            if (suffix != null) {
                throw new BusinessValidationException(
                    "FREE_FORMAT_ATTACHMENT_INVALID",
                    "填写文件扩展名时附件内容不能为空"
                );
            }
            return;
        }
        String compact = attachment.replaceAll("\\s", "");
        if (compact.length() > UPLINK_ATTACHMENT_MAX_LENGTH) {
            throw new BusinessValidationException(
                "FREE_FORMAT_ATTACHMENT_INVALID",
                "上行自由格式附件不能超过 2,000,000 字符"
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
        if (suffix == null) {
            throw new BusinessValidationException(
                "FREE_FORMAT_SUFFIX_REQUIRED",
                "自由格式报文带附件时文件扩展名不能为空"
            );
        }
        if (!suffix.matches("[a-zA-Z0-9]{1,4}")) {
            throw new BusinessValidationException(
                "FREE_FORMAT_SUFFIX_INVALID",
                "文件扩展名必须为 1—4 位字母或数字"
            );
        }
        if (!ALLOWED_FILE_SUFFIXES.contains(suffix.toLowerCase(Locale.ROOT))) {
            throw new BusinessValidationException(
                "FREE_FORMAT_SUFFIX_INVALID",
                "文件扩展名不在公共控制分册允许的范围内"
            );
        }
    }

    /**
     * 校验扩展属性名称和值，转发时保留原始顺序和重复项。
     *
     * <p>实现要点：属性名必须为 1—150 字符，属性值不能为空白；数量不设业务上限，
     * 由报文总长度和 XSD 约束兜底，避免在仿真器里引入规范未规定的限制。
     *
     * @param request 已解析的自由格式字段。
     */
    private void requireExtensions(ParsedXmlMessage request) {
        List<PublicControlExtensionInfo> extensions =
            request.getFreeFormatExtensions();
        if (extensions == null) {
            return;
        }
        for (PublicControlExtensionInfo extension : extensions) {
            if (extension == null) {
                throw new BusinessValidationException(
                    "FREE_FORMAT_EXTENSION_INVALID",
                    "扩展属性不能为空行"
                );
            }
            String name = trim(extension.getName());
            if (name == null || name.length() > MAX_EXTENSION_NAME_LENGTH) {
                throw new BusinessValidationException(
                    "FREE_FORMAT_EXTENSION_INVALID",
                    "扩展属性名长度必须为 1—150 字符"
                );
            }
            String value = trim(extension.getValue());
            if (value == null) {
                throw new BusinessValidationException(
                    "FREE_FORMAT_EXTENSION_INVALID",
                    "扩展属性值不能为空"
                );
            }
        }
    }

    /**
     * 校验非票交所接收方当前不处于 CCM014 标记的故障状态。
     *
     * <p>实现要点：公共控制分册规定故障渠道既不能发送报文，也不能接收其他渠道发给它的报文；
     * 发送方故障已由入站故障门禁拦截，这里只补充接收方故障检查。
     *
     * @param receiverChannel 已校验的接收方 6 位渠道代码。
     */
    private void requireReceiverAvailable(String receiverChannel) {
        if (operatingStatusService.isFaulted(receiverChannel)) {
            throw new BusinessValidationException(
                "RECEIVER_CHANNEL_FAULT",
                "接收方渠道 " + receiverChannel + " 处于 FA00 故障状态，票交所不受理发送给该渠道的报文"
            );
        }
    }

    /**
     * 校验渠道和机构参与者成对存在且状态有效。
     *
     * <p>实现要点：先匹配运行配置中的机构 A、机构 B 和静态对手，再查询业务主体机构参与者
     * 主数据；配置中存在的渠道必须使用配置的参与者代码，避免同一渠道出现第二个身份。
     *
     * @param channelCode 6 位业务办理渠道代码。
     * @param participantCode 1—9 位机构参与者代码。
     * @param roleLabel 中文角色说明，用于错误提示。
     */
    private void requireParticipantPair(
        String channelCode,
        String participantCode,
        String roleLabel
    ) {
        SimulatorProperties.Participant configured =
            properties.findByChannelCode(channelCode);
        if (configured != null
            && !isBlank(configured.getParticipantCode())
            && trim(configured.getParticipantCode()).equals(participantCode)) {
            return;
        }
        BranchParticipantRecord branch = subjectMapper.findBranch(
            channelCode,
            participantCode
        );
        if (branch == null || !isActiveStatus(branch.getBranchStatus())) {
            throw new BusinessValidationException(
                "FREE_FORMAT_PARTICIPANT_INVALID",
                roleLabel + "渠道与机构参与者不存在或已停用"
            );
        }
    }

    /**
     * 校验渠道至少存在一个有效机构参与者。
     *
     * <p>实现要点：接收方未填写参与者代码时，至少要求渠道在运行配置或业务主体主数据中
     * 有有效机构，防止自由格式报文被转发到拼写错误的渠道。
     *
     * @param channelCode 6 位业务办理渠道代码。
     */
    private void requireKnownChannel(String channelCode) {
        if (properties.findByChannelCode(channelCode) != null) {
            return;
        }
        com.finance.billsim.domain.BusinessChannelRecord channel =
            subjectMapper.findChannel(channelCode);
        if (channel != null && isActiveStatus(channel.getChannelStatus())) {
            return;
        }
        for (BranchParticipantRecord branch : subjectMapper.findBranches()) {
            if (channelCode.equals(trim(branch.getBusinessChannelCode()))
                && isActiveStatus(branch.getBranchStatus())) {
                return;
            }
        }
        throw new BusinessValidationException(
            "FREE_FORMAT_RECEIVER_INVALID",
            "接收方渠道不存在或已停用"
        );
    }

    /**
     * 生成失败 CIM001 并把原报文标记为拒绝。
     *
     * <p>实现要点：失败确认的接收方固定为报文头发起渠道，处理结果码使用统一失败码，
     * 说明中保留稳定业务错误码和具体原因；原上行报文和失败确认在同一事务内提交。
     *
     * @param source 已留痕的 CCM008 上行报文。
     * @param request 已解析的自由格式字段。
     * @param exception 业务校验失败异常。
     *
     * @return 统一格式的拒绝说明。
     */
    private String reject(
        MessageRecord source,
        ParsedXmlMessage request,
        BusinessValidationException exception
    ) {
        recordConfirmation(
            source,
            request,
            trim(source.getSenderChannelCode()),
            false,
            exception.getCode() + ": " + exception.getMessage()
        );
        messageMapper.markProcessed(
            source.getId(),
            "REJECTED",
            exception.getCode(),
            properties.getFailureCode(),
            null
        );
        return "rejected: " + exception.getCode() + ": " + exception.getMessage();
    }

    /**
     * 生成并留痕 CIM001 通用业务确认，按发起渠道决定是否登记真实 Outbox。
     *
     * <p>实现要点：确认报文关联原 CCM008 的业务报文标识；报文头发送方为票交所、接收方为
     * 发起渠道；内部虚拟渠道只落库并标记 `COMPLETED`，外部渠道登记 `PENDING` 下行任务。
     *
     * @param source 当前上行报文。
     * @param request 当前上行解析字段。
     * @param receiverChannel 确认接收渠道。
     * @param success true 表示受理成功，false 表示业务校验失败。
     * @param message 确认说明文本。
     */
    private void recordConfirmation(
        MessageRecord source,
        ParsedXmlMessage request,
        String receiverChannel,
        boolean success,
        String message
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = simulatorXmlWriter.cim001(
            messageId,
            LocalDateTime.now(clock),
            request.getMessageId(),
            request.getMessageCreatedAt(),
            success
                ? properties.getSuccessCode()
                : properties.getFailureCode(),
            truncate(message),
            null
        );
        TransportHeader header = headerFactory.outgoing(
            CIM001,
            messageId,
            properties.getExchangeChannelCode(),
            receiverChannel,
            receiverChannel,
            properties.getExchangeChannelCode(),
            "D"
        );
        recordDownlink(
            source,
            CIM001,
            xml,
            header,
            receiverChannel,
            "EXCHANGE",
            logicalDirection(receiverChannel)
        );
    }

    /**
     * 生成并留痕转发给接收方的下行 CCM008。
     *
     * <p>实现要点：报文体保留原发起方、接收方、正文、附件、扩展名和扩展属性；报文头发送方
     * 为票交所、接收方为业务接收渠道，`OrigSender` 为发起渠道、`OrigReceiver` 为接收渠道，
     * 满足概述分册对转发报文头的约定。
     *
     * @param source 查询上行报文。
     * @param request 已解析的自由格式字段。
     * @param senderChannel 已校验的发起方渠道。
     * @param receiverChannel 已校验的接收方渠道。
     */
    private void recordForward(
        MessageRecord source,
        ParsedXmlMessage request,
        String senderChannel,
        String receiverChannel
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.ccm008Down(
            messageId,
            LocalDateTime.now(clock),
            request.getFreeFormatSenderChannelCode(),
            request.getFreeFormatSenderParticipantCode(),
            request.getFreeFormatReceiverChannelCode(),
            request.getFreeFormatReceiverParticipantCode(),
            request.getFreeFormatContent(),
            request.getFreeFormatAttachment(),
            request.getFreeFormatFileSuffix(),
            request.getFreeFormatExtensions()
        );
        TransportHeader header = headerFactory.outgoing(
            CCM008,
            messageId,
            properties.getExchangeChannelCode(),
            receiverChannel,
            senderChannel,
            receiverChannel,
            "D"
        );
        recordDownlink(
            source,
            CCM008,
            xml,
            header,
            receiverChannel,
            "EXCHANGE",
            logicalDirection(receiverChannel)
        );
    }

    /**
     * 留痕一条票交所生成的报文，并按目标渠道决定是否登记真实 Outbox。
     *
     * <p>实现要点：外部目标先检查 TICKET_SYSTEM_DOWNLINK_URL；内部目标使用 `COMPLETED`
     * 且不写 Outbox，外部目标使用 `GENERATED` 并登记 `PENDING` 任务。
     *
     * @param source 当前上行报文。
     * @param messageCode 生成报文编号。
     * @param xml 生成报文体。
     * @param header 生成报文头。
     * @param targetChannel 目标 6 位渠道代码。
     * @param origin 报文来源，固定为 EXCHANGE。
     * @param logicalDirection 逻辑方向，用于下行页分类展示。
     */
    private void recordDownlink(
        MessageRecord source,
        String messageCode,
        String xml,
        TransportHeader header,
        String targetChannel,
        String origin,
        String logicalDirection
    ) {
        boolean internal = properties.isInternalSimulatedTarget(targetChannel);
        boolean hasEndpoint = endpointPolicy != null
            ? endpointPolicy.hasEndpointFor(targetChannel)
            : !isBlank(properties.getDownlinkEndpointUrl());
        if (!internal && !hasEndpoint) {
            throw new BusinessValidationException(
                "DOWNLINK_ENDPOINT_NOT_CONFIGURED",
                "目标渠道不是内部虚拟主体，且未配置外部票据系统下行回调地址"
            );
        }
        Long rootMessageId = source.getRootMessageId() == null
            ? source.getId()
            : source.getRootMessageId();
        MessageRecord generated = messageRecorder.recordGenerated(
            messageCode,
            xml,
            header,
            source.getCorrelationId(),
            rootMessageId,
            source.getId(),
            source.getBusinessCaseId(),
            origin,
            logicalDirection,
            internal ? "COMPLETED" : "GENERATED"
        );
        if (!internal) {
            OutboxRecord outbox = outboxService.enqueueToA(generated, 1);
            if (outbox == null) {
                throw new BusinessValidationException(
                    "DOWNLINK_ENQUEUE_FAILED",
                    "下行任务登记失败"
                );
            }
        }
    }

    /**
     * 把目标渠道映射为前端展示的逻辑方向。
     *
     * <p>实现要点：机构 A 使用 EX_TO_A，机构 B 使用 EX_TO_B，其余使用 EX_TO_EXT。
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
     * 把 CIM001 处理说明截断到 PrcMsg 允许的长度。
     *
     * <p>实现要点：CIM001 的 `PrcMsg` 最长 256 字符；保留前 240 字符并追加省略号，
     * 保证失败确认本身可以通过 XSD 校验并落库。
     *
     * @param value 原始处理说明。
     *
     * @return 不超过 256 字符的说明文本。
     */
    private String truncate(String value) {
        String text = value == null ? "自由格式信息处理失败" : value;
        if (text.length() <= MAX_CONFIRM_MESSAGE_LENGTH) {
            return text;
        }
        return text.substring(0, MAX_CONFIRM_MESSAGE_LENGTH) + "...";
    }

    /**
     * 判断字符串是否为 6 位数字。
     *
     * <p>实现要点：空值按不匹配处理，避免空渠道进入路由。
     *
     * @param value 待判断的渠道代码。
     *
     * @return 6 位数字返回 true。
     */
    private boolean isSixDigits(String value) {
        return value != null && value.matches("[0-9]{6}");
    }

    /**
     * 判断机构参与者状态是否有效。
     *
     * <p>实现要点：兼容历史数据中的 ACTIVE 和规范代码 ST01，其他值视为停用。
     *
     * @param status 机构参与者状态。
     *
     * @return 有效返回 true。
     */
    private boolean isActiveStatus(String status) {
        return "ACTIVE".equals(status) || "ST01".equals(status);
    }

    /**
     * 去除字符串首尾空白，空字符串转为 null。
     *
     * <p>实现要点：统一处理 null 和空白，供渠道、参与者和扩展属性判断复用。
     *
     * @param value 待处理字符串。
     *
     * @return 去空白后的字符串；空值返回 null。
     */
    private String trim(String value) {
        if (value == null) {
            return null;
        }
        String text = value.trim();
        return text.isEmpty() ? null : text;
    }

    /**
     * 判断字符串是否为空白。
     *
     * <p>实现要点：null、空串和仅空格都视为空白。
     *
     * @param value 待判断字符串。
     *
     * @return 空白返回 true。
     */
    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
