package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.ParticipantReference;
import com.finance.billsim.protocol.ParticipantRole;
import com.finance.billsim.protocol.TransportHeader;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * 入站报文 33 位报文标识号的格式、日期、渠道和参与者段门禁。
 *
 * <p><b>职责契约：</b>业务边界：本类只校验 `MsgId/Id` 的组成规则，并在失败时生成失败
 * `CIM.001.002`、把原报文标记为 `REJECTED`；不解析其他业务字段、不判断登录、故障、
 * PKM 登记或企业报备。
 * <p><b>结构说明：</b>核心协作者为业务日期提供者、通用确认服务、运行配置和业务主体主数据；
 * 入口为 {@code validate}。渠道级报文（CCM005/CCM013/PKM001/PKM003）要求参与者段为
 * `000000000`；CCM008/009/010 取报文体中的明确参与者；其他报文取报文内 9 位参与者集合，
 * 解析不到时回退到 `000000000` 和该渠道已登记的有效参与者。
 * <p><b>关键不变量：</b>校验失败不得进入业务处理器；已留痕的入站报文必须保留并标记拒绝；
 * 日期必须使用票交所业务日期，不得使用服务器自然日。
 */
@Component
public class InboundMessageIdGateService {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final String EXCHANGE_PARTICIPANT = "000000000";
    private static final String CCM005 = "CCM.005.002";
    private static final String CCM008 = "CCM.008.002";
    private static final String CCM009 = "CCM.009.002";
    private static final String CCM010 = "CCM.010.002";
    private static final String CCM013 = "CCM.013.002";
    private static final String PKM001 = "PKM.001.001";
    private static final String PKM003 = "PKM.003.001";
    private static final Set<String> CHANNEL_LEVEL_CODES;

    static {
        Set<String> codes = new LinkedHashSet<String>();
        codes.add(CCM005);
        codes.add(CCM013);
        codes.add(PKM001);
        codes.add(PKM003);
        CHANNEL_LEVEL_CODES = Collections.unmodifiableSet(codes);
    }

    private final BusinessDateProvider businessDateProvider;
    private final InboundConfirmationService confirmationService;
    private final SimulatorProperties properties;
    private final BusinessSubjectMapper subjectMapper;

    /**
     * 构造报文标识门禁并保存运行期协作者。
     *
     * <p>实现要点：只保存日期、确认、配置和主体主数据依赖，构造过程不读取数据库。
     *
     * @param businessDateProvider 票交所业务日期提供者。
     * @param confirmationService 通用业务确认服务。
     * @param properties 仿真器运行配置。
     * @param subjectMapper 业务主体主数据查询接口。
     */
    public InboundMessageIdGateService(
        BusinessDateProvider businessDateProvider,
        InboundConfirmationService confirmationService,
        SimulatorProperties properties,
        BusinessSubjectMapper subjectMapper
    ) {
        this.businessDateProvider = businessDateProvider;
        this.confirmationService = confirmationService;
        this.properties = properties;
        this.subjectMapper = subjectMapper;
    }

    /**
     * 校验入站报文标识号，通过时返回 null。
     *
     * <p>实现要点：依次校验 33 位数字、发送渠道前缀、业务日期和参与者段；任一失败都生成
     * 失败确认并返回 `REJECTED` 结果，避免进入业务处理器。
     *
     * @param source 已留痕的入站报文。
     * @param request 已解析的报文业务字段。
     * @param header 已解析的 191 字节传输头。
     *
     * @return 校验通过返回 null；失败返回拒绝结果。
     */
    public InboundResult validate(
        MessageRecord source,
        ParsedXmlMessage request,
        TransportHeader header
    ) {
        String messageId = trim(request.getMessageId());
        if (messageId == null || !messageId.matches("[0-9]{33}")) {
            return reject(
                source,
                request,
                "MESSAGE_ID_FORMAT_INVALID",
                "报文标识号必须为 33 位数字"
            );
        }
        String senderChannel = trim(header.getSenderId());
        String initiatorChannel = initiatorChannel(source.getMessageCode(), request);
        if (initiatorChannel != null && !initiatorChannel.equals(senderChannel)) {
            return reject(
                source,
                request,
                "MESSAGE_SENDER_CHANNEL_MISMATCH",
                "报文业务办理渠道必须与传输头发送渠道一致"
            );
        }
        if (senderChannel == null
            || !allowedChannels(source.getMessageCode(), request, senderChannel)
                .contains(messageId.substring(0, 6))) {
            return reject(
                source,
                request,
                "MESSAGE_ID_CHANNEL_MISMATCH",
                "报文标识号前 6 位必须为报文发送渠道或业务发起方渠道"
            );
        }
        String expectedDate = DATE.format(businessDateProvider.currentDate());
        if (!messageId.substring(15, 23).equals(expectedDate)) {
            return reject(
                source,
                request,
                "MESSAGE_ID_DATE_NOT_CURRENT",
                "报文标识号日期必须为当前票交所业务日期 " + expectedDate
            );
        }
        Set<String> allowed;
        try {
            allowed = allowedParticipants(
                source.getMessageCode(),
                request,
                senderChannel
            );
        } catch (BusinessValidationException exception) {
            return reject(
                source,
                request,
                exception.getCode(),
                exception.getMessage()
            );
        }
        if (!allowed.contains(messageId.substring(6, 15))) {
            return reject(
                source,
                request,
                "MESSAGE_ID_PARTICIPANT_MISMATCH",
                "报文标识号第 7—15 位与报文参与者不匹配"
            );
        }
        return null;
    }

    /**
     * 解析报文业务发起方角色。
     *
     * @param messageCode 报文编号。
     * @return 发起方角色；非业务申请类报文返回 null。
     */
    private ParticipantRole initiatorRole(String messageCode) {
        if ("NES.001.001".equals(messageCode)
            || "NES.002.001".equals(messageCode)
            || "NES.003.001".equals(messageCode)) {
            return ParticipantRole.DRAWER;
        }
        if ("NES.004.001".equals(messageCode)) {
            return ParticipantRole.GUARANTEED_PARTY;
        }
        if ("NES.005.001".equals(messageCode)) {
            return ParticipantRole.CREDIT_ENHANCER;
        }
        if ("NES.006.001".equals(messageCode)) {
            return ParticipantRole.ENDORSER;
        }
        if ("NES.007.001".equals(messageCode)) {
            return ParticipantRole.DISCOUNT_APPLICANT;
        }
        if ("NES.008.001".equals(messageCode)) {
            return ParticipantRole.DISCOUNT_INVESTOR;
        }
        if ("NES.009.001".equals(messageCode)) {
            return ParticipantRole.PLEDGOR;
        }
        if ("NES.010.001".equals(messageCode)) {
            return ParticipantRole.PLEDGEE;
        }
        if ("NES.011.001".equals(messageCode)) {
            return ParticipantRole.PAYMENT_APPLICANT;
        }
        if ("NES.012.001".equals(messageCode)) {
            return ParticipantRole.RECOURSER;
        }
        if ("NES.013.001".equals(messageCode)) {
            return ParticipantRole.RECOURSEE;
        }
        if ("NES.014.001".equals(messageCode)
            || "NES.015.001".equals(messageCode)
            || "CIM.002.002".equals(messageCode)) {
            return ParticipantRole.APPLICANT;
        }
        if ("NES.016.001".equals(messageCode)) {
            return ParticipantRole.PAYMENT_PAYER;
        }
        if ("CIM.004.002".equals(messageCode)) {
            return ParticipantRole.SIGNER;
        }
        if ("CIM.023.001".equals(messageCode)) {
            return ParticipantRole.MAINTAINER;
        }
        return null;
    }

    /**
     * 解析报文业务发起方渠道。
     *
     * @param messageCode 报文编号。
     * @param request 已解析报文。
     * @return 发起方渠道；无法解析时返回 null。
     */
    private String initiatorChannel(String messageCode, ParsedXmlMessage request) {
        ParticipantRole role = initiatorRole(messageCode);
        if (role == null) {
            return null;
        }
        ParticipantReference initiator = request.getParticipant(role);
        return initiator == null ? null : trim(initiator.getChannelCode());
    }

    /**
     * 计算当前报文允许的 33 位标识号渠道前缀。
     *
     * <p>实现要点：渠道级 CCM/PKM 报文只允许报文头发送渠道；CCM008/009/010 允许报文体中的
     * 发起方/查复方/查询方渠道；其他业务报文允许报文头发送渠道和报文内参与者渠道，兼容
     * 票交所代发/转发场景下业务发起方与传输发送方不同的情况。
     *
     * @param messageCode 报文编号。
     * @param request 已解析的报文业务字段。
     * @param senderChannel 报文头发送渠道。
     *
     * @return 返回允许的 6 位渠道代码集合。
     */
    private Set<String> allowedChannels(
        String messageCode,
        ParsedXmlMessage request,
        String senderChannel
    ) {
        Set<String> channels = new LinkedHashSet<String>();
        channels.add(senderChannel);
        if (CHANNEL_LEVEL_CODES.contains(messageCode)) {
            return channels;
        }
        if (CCM008.equals(messageCode)) {
            addChannel(channels, request.getFreeFormatSenderChannelCode());
            return channels;
        }
        if (CCM009.equals(messageCode)) {
            addChannel(channels, request.getQueryInitiatorChannelCode());
            return channels;
        }
        if (CCM010.equals(messageCode)) {
            addChannel(channels, request.getQueryResponderChannelCode());
            return channels;
        }
        String initiatorChannel = initiatorChannel(messageCode, request);
        if (initiatorChannel != null) {
            channels.add(initiatorChannel);
            return channels;
        }
        if (request.getParticipants() != null) {
            for (ParticipantReference participant : request.getParticipants().values()) {
                if (participant != null) {
                    addChannel(channels, participant.getChannelCode());
                }
            }
        }
        return channels;
    }

    /**
     * 把 6 位渠道代码加入集合。
     *
     * <p>实现要点：空值和非 6 位数字不加入，避免无效值放宽前缀校验。
     *
     * @param target 目标集合。
     * @param value 渠道代码。
     */
    private void addChannel(Set<String> target, String value) {
        String channel = trim(value);
        if (channel != null && channel.matches("[0-9]{6}")) {
            target.add(channel);
        }
    }

    /**
     * 计算当前报文允许的 9 位参与者段。
     *
     * <p>实现要点：渠道级报文固定 `000000000`；CCM008 取 `Sndr/BrId`，缺省或 `0` 回退
     * `000000000`；CCM009/010 取查询方/查复方；其他报文取报文内 9 位参与者集合，集合为空时
     * 回退到 `000000000` 和该渠道已登记的有效参与者。
     *
     * @param messageCode 报文编号。
     * @param request 已解析的报文业务字段。
     * @param senderChannel 报文头发送渠道。
     *
     * @return 返回允许的参与者代码集合。
     */
    private Set<String> allowedParticipants(
        String messageCode,
        ParsedXmlMessage request,
        String senderChannel
    ) {
        if (CHANNEL_LEVEL_CODES.contains(messageCode)) {
            return Collections.singleton(EXCHANGE_PARTICIPANT);
        }
        if (CCM008.equals(messageCode)) {
            String participant = trim(request.getFreeFormatSenderParticipantCode());
            if (participant == null || "0".equals(participant)) {
                return Collections.singleton(EXCHANGE_PARTICIPANT);
            }
            if (!participant.matches("[0-9]{9}")) {
                throw new BusinessValidationException(
                    "MESSAGE_ID_PARTICIPANT_INVALID",
                    "CCM008 发起方参与者代码必须为 9 位数字或 0"
                );
            }
            return Collections.singleton(participant);
        }
        if (CCM009.equals(messageCode)) {
            return Collections.singleton(
                requireParticipant(request.getQueryInitiatorParticipantCode(), "CCM009 查询方")
            );
        }
        if (CCM010.equals(messageCode)) {
            return Collections.singleton(
                requireParticipant(request.getQueryResponderParticipantCode(), "CCM010 查复方")
            );
        }
        ParticipantRole initiatorRole = initiatorRole(messageCode);
        if (initiatorRole != null) {
            ParticipantReference initiator = request.getParticipant(initiatorRole);
            String identifier = initiator == null ? null : trim(initiator.getIdentifier());
            if (identifier != null
                && identifier.matches("[0-9]{9}")
                && !identifier.matches("0+")) {
                return Collections.singleton(identifier);
            }
        }
        Set<String> participants = new LinkedHashSet<String>();
        if (request.getParticipants() != null) {
            for (ParticipantReference participant : request.getParticipants().values()) {
                if (participant == null) {
                    continue;
                }
                String identifier = trim(participant.getIdentifier());
                if (identifier != null
                    && identifier.matches("[0-9]{9}")
                    && !identifier.matches("0+")) {
                    participants.add(identifier);
                }
            }
        }
        if (!participants.isEmpty()) {
            // 应答类报文可能只带原申请标识、不带发起方参与者容器；发起方属于发送渠道时，
            // 允许使用该渠道已登记的有效参与者，避免把合法应答误判为报文外参与者。
            // 企业发起方不是 9 位机构参与者时，渠道级 000000000 也允许。
            participants.add(EXCHANGE_PARTICIPANT);
            participants.addAll(channelParticipants(senderChannel));
            return participants;
        }
        Set<String> fallback = new LinkedHashSet<String>();
        fallback.add(EXCHANGE_PARTICIPANT);
        fallback.addAll(channelParticipants(senderChannel));
        return fallback;
    }

    /**
     * 校验并返回固定 9 位参与者代码。
     *
     * <p>实现要点：空值或非 9 位数字直接拒绝，避免不规范的参与者段进入核对。
     *
     * @param value 参与者代码。
     * @param label 中文角色说明。
     *
     * @return 返回 9 位参与者代码。
     */
    private String requireParticipant(String value, String label) {
        String participant = trim(value);
        if (participant == null || !participant.matches("[0-9]{9}")) {
            throw new BusinessValidationException(
                "MESSAGE_ID_PARTICIPANT_INVALID",
                label + "参与者代码必须为 9 位数字"
            );
        }
        return participant;
    }

    /**
     * 读取渠道在运行配置和业务主体主数据中的有效 9 位参与者代码。
     *
     * <p>实现要点：配置中的机构 A/B/静态对手优先；再按渠道读取有效机构参与者；
     * 结果按出现顺序去重，供无法从报文解析参与者时回退使用。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 返回该渠道的有效参与者代码集合。
     */
    private Set<String> channelParticipants(String channelCode) {
        Set<String> result = new LinkedHashSet<String>();
        if (channelCode == null) {
            return result;
        }
        SimulatorProperties.Participant configured =
            properties.findByChannelCode(channelCode);
        if (configured != null) {
            addParticipant(result, configured.getParticipantCode());
        }
        for (BranchParticipantRecord branch : subjectMapper.findBranches()) {
            if (channelCode.equals(trim(branch.getBusinessChannelCode()))
                && isActive(branch.getBranchStatus())) {
                addParticipant(result, branch.getParticipantCode());
            }
        }
        return result;
    }

    /**
     * 把 9 位参与者代码加入集合。
     *
     * <p>实现要点：空值、非 9 位和全 0 值不加入，避免回退集合被无效值占满。
     *
     * @param target 目标集合。
     * @param value 参与者代码。
     */
    private void addParticipant(Set<String> target, String value) {
        String participant = trim(value);
        if (participant != null
            && participant.matches("[0-9]{9}")
            && !participant.matches("0+")) {
            target.add(participant);
        }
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
    private boolean isActive(String status) {
        return "ACTIVE".equals(status) || "ST01".equals(status);
    }

    /**
     * 生成失败确认并返回拒绝结果。
     *
     * <p>实现要点：统一委托通用确认服务，保证错误码、失败码和原报文状态一致。
     *
     * @param source 已留痕的入站报文。
     * @param request 已解析的报文业务字段。
     * @param code 错误码。
     * @param message 错误说明。
     *
     * @return 返回拒绝结果。
     */
    private InboundResult reject(
        MessageRecord source,
        ParsedXmlMessage request,
        String code,
        String message
    ) {
        return confirmationService.reject(source, request, code, message);
    }

    /**
     * 去除首尾空白并把空串转为 null。
     *
     * <p>实现要点：统一处理 null 和空白，避免把空白渠道或参与者写入比较。
     *
     * @param value 待处理字符串。
     *
     * @return 处理后的字符串或 null。
     */
    private String trim(String value) {
        if (value == null) {
            return null;
        }
        String text = value.trim();
        return text.isEmpty() ? null : text;
    }
}
