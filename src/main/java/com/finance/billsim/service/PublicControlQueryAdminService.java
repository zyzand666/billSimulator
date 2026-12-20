package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.MessagePayloadRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PublicControlExtensionInfo;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.PublicControlXmlWriter;
import com.finance.billsim.protocol.SecureXmlMessageParser;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.protocol.XmlDeclarations;
import com.finance.billsim.web.PublicControlExtensionRequest;
import com.finance.billsim.web.PublicControlQueryRequest;
import com.finance.billsim.web.PublicControlReplyRequest;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 公共控制管理端查询/查复上行报文构造器。
 *
 * <p><b>职责契约：</b>业务边界：本类把页面或联调请求转换为符合 CCM009/CCM010 XSD 的
 * 上行报文，并交给统一入站流程；转发、确认和内部/外部路由由 CcmQueryProcessingService 处理。
 * <p><b>结构说明：</b>核心协作者包括 XML 组装器、报文头工厂、报文头编解码、统一入站服务、
 * 原查询读取和参与者校验器；本类不直接写 Outbox。
 * <p><b>关键不变量：</b>构造的上行报文必须由查询方/查复方自己的渠道和机构参与者发送；
 * 查复必须使用原查询的业务报文标识，不得伪造原查询。
 */
@Service
public class PublicControlQueryAdminService {
    private static final String CCM009 = "CCM.009.002";
    private static final String CCM010 = "CCM.010.002";

    private final PublicControlXmlWriter xmlWriter;
    private final PublicControlParticipantResolver participantResolver;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final InboundMessageService inboundMessageService;
    private final MessageMapper messageMapper;
    private final SecureXmlMessageParser xmlParser;
    private final MessageIdService messageIdService;
    private final SimulatorProperties properties;
    private final Clock clock;

    /**
     * 构造管理端查询/查复构造器并保存运行期协作者。
     *
     * <p>实现要点：只保存 XML、报文头、入站、原查询读取和配置组件，构造器不访问数据库。
     *
     * @param xmlWriter 公共控制 XML 组装器。
     * @param participantResolver 查询方/查复方参与者校验器。
     * @param headerFactory 191 字节报文头工厂。
     * @param headerCodec 报文头编解码器。
     * @param inboundMessageService 统一入站处理服务。
     * @param messageMapper 报文查询接口。
     * @param xmlParser 安全 XML 解析组件。
     * @param messageIdService 报文标识号生成组件。
     * @param properties 仿真器运行配置。
     * @param clock 统一业务时钟。
     */
    public PublicControlQueryAdminService(
        PublicControlXmlWriter xmlWriter,
        PublicControlParticipantResolver participantResolver,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        InboundMessageService inboundMessageService,
        MessageMapper messageMapper,
        SecureXmlMessageParser xmlParser,
        MessageIdService messageIdService,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.xmlWriter = xmlWriter;
        this.participantResolver = participantResolver;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.inboundMessageService = inboundMessageService;
        this.messageMapper = messageMapper;
        this.xmlParser = xmlParser;
        this.messageIdService = messageIdService;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 构造查询方上行 CCM009 并交给统一入站流程。
     *
     * <p>实现要点：先校验查询方/查复方、查询日期、8 位书号和内容，再用查询方渠道生成
     * 上行报文头；报文头 OrigSender=查询方、OrigReceiver=票交所。
     *
     * @param request 管理端查询请求。
     *
     * @return 返回统一入站处理结果。
     */
    public InboundResult submitQuery(PublicControlQueryRequest request) {
        if (request == null) {
            throw new BusinessValidationException(
                "QUERY_REQUEST_REQUIRED",
                "业务查询请求不能为空"
            );
        }
        PublicControlParticipant query = participantResolver.require(
            request.getQueryChannelCode(),
            request.getQueryParticipantCode(),
            "查询方"
        );
        PublicControlParticipant responder = participantResolver.require(
            request.getResponderChannelCode(),
            request.getResponderParticipantCode(),
            "查复方"
        );
        LocalDate queryDate = requireDate(
            request.getQueryDate(),
            "QUERY_DATE_INVALID",
            "查询日期必须为 yyyy-MM-dd"
        );
        requireEightDigits(
            request.getQueryId(),
            "QUERY_ID_INVALID",
            "查询书号必须为 8 位数字"
        );
        String content = requireContent(
            request.getContent(),
            "QUERY_CONTENT_INVALID",
            "查询内容必须为 1—1000 字符"
        );
        List<PublicControlExtensionInfo> extensions = buildExtensions(
            request.getExtensions()
        );
        String messageId = messageIdService.nextChannelMessageId(
            query.getChannelCode(),
            query.getParticipantCode()
        );
        String xml = xmlWriter.ccm009Up(
            messageId,
            LocalDateTime.now(clock),
            query.getChannelCode(),
            query.getParticipantCode(),
            responder.getChannelCode(),
            responder.getParticipantCode(),
            queryDate,
            request.getQueryId().trim(),
            content,
            extensions
        );
        TransportHeader header = headerFactory.outgoing(
            CCM009,
            messageId,
            query.getChannelCode(),
            properties.getExchangeChannelCode(),
            query.getChannelCode(),
            responder.getChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 读取原 CCM009 并构造查复方上行 CCM010，交给统一入站流程。
     *
     * <p>实现要点：原查询必须存在且为 CCM009；查复方必须与原 Rspnr 一致；
     * 上行报文头 OrigSender=查复方、OrigReceiver=票交所，OrgnlMsgId 使用原查询业务标识。
     *
     * @param request 管理端查复请求。
     *
     * @return 返回统一入站处理结果。
     */
    public InboundResult submitReply(PublicControlReplyRequest request) {
        if (request == null || request.getOriginalQueryInstanceId() == null) {
            throw new BusinessValidationException(
                "REPLY_REQUEST_REQUIRED",
                "业务查复请求必须指定原查询报文实例"
            );
        }
        MessageRecord original = messageMapper.findById(
            request.getOriginalQueryInstanceId()
        );
        if (original == null) {
            throw new BusinessValidationException(
                "ORIGINAL_QUERY_NOT_FOUND",
                "原查询报文实例不存在"
            );
        }
        if (!CCM009.equals(original.getMessageCode())) {
            throw new BusinessValidationException(
                "ORIGINAL_QUERY_INVALID",
                "原查询报文不是 CCM009 业务查询"
            );
        }
        if (!"D".equals(original.getDirection())) {
            throw new BusinessValidationException(
                "ORIGINAL_QUERY_INVALID",
                "原查询必须是已转发给查复方的下行 CCM009"
            );
        }
        MessagePayloadRecord payload = messageMapper.findPayload(original.getId());
        if (payload == null || payload.getRawXml() == null) {
            throw new BusinessValidationException(
                "ORIGINAL_QUERY_INVALID",
                "原查询报文缺少原始 XML"
            );
        }
        ParsedXmlMessage query = xmlParser.parse(
            XmlDeclarations.ensureDeclaration(payload.getRawXml().trim())
                .getBytes(StandardCharsets.UTF_8)
        );
        PublicControlParticipant responder = participantResolver.require(
            request.getReplyChannelCode(),
            request.getReplyParticipantCode(),
            "查复方"
        );
        if (!equals(responder.getChannelCode(), query.getQueryResponderChannelCode())
            || !equals(
                responder.getParticipantCode(),
                query.getQueryResponderParticipantCode()
            )) {
            throw new BusinessValidationException(
                "REPLY_QUERY_MISMATCH",
                "查复方与原查询的查复方不一致"
            );
        }
        LocalDate replyDate = requireDate(
            request.getReplyDate(),
            "REPLY_DATE_INVALID",
            "查复日期必须为 yyyy-MM-dd"
        );
        requireEightDigits(
            request.getReplyId(),
            "REPLY_ID_INVALID",
            "查复书号必须为 8 位数字"
        );
        String content = requireContent(
            request.getContent(),
            "REPLY_CONTENT_INVALID",
            "查复内容必须为 1—1000 字符"
        );
        List<PublicControlExtensionInfo> extensions = buildExtensions(
            request.getExtensions()
        );
        String messageId = messageIdService.nextChannelMessageId(
            responder.getChannelCode(),
            responder.getParticipantCode()
        );
        String xml = xmlWriter.ccm010Up(
            messageId,
            LocalDateTime.now(clock),
            original.getMessageId(),
            original.getMessageCreatedAt(),
            query.getQueryInitiatorChannelCode(),
            query.getQueryInitiatorParticipantCode(),
            responder.getChannelCode(),
            responder.getParticipantCode(),
            query.getQueryDate(),
            query.getQueryId(),
            replyDate,
            request.getReplyId().trim(),
            content,
            extensions
        );
        TransportHeader header = headerFactory.outgoing(
            CCM010,
            messageId,
            responder.getChannelCode(),
            properties.getExchangeChannelCode(),
            responder.getChannelCode(),
            query.getQueryInitiatorChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 解析必填 ISO 日期。
     *
     * <p>实现要点：空值和格式错误都抛出指定错误码；成功返回 LocalDate。
     *
     * @param value 日期文本，格式为 yyyy-MM-dd。
     * @param code 校验失败错误码。
     * @param message 校验失败时返回的中文说明。
     *
     * @return 返回解析后的日期。
     */
    private LocalDate requireDate(String value, String code, String message) {
        String text = value == null ? "" : value.trim();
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
     * 校验固定 8 位数字书号。
     *
     * <p>实现要点：空值或非 8 位数字都拒绝，避免渠道内部编号进入报文。
     *
     * @param value 书号文本，必须为 8 位数字。
     * @param code 校验失败错误码。
     * @param message 校验失败时返回的中文说明。
     */
    private void requireEightDigits(String value, String code, String message) {
        String text = value == null ? "" : value.trim();
        if (!text.matches("[0-9]{8}")) {
            throw new BusinessValidationException(code, message);
        }
    }

    /**
     * 校验查询/查复内容并返回去空白后的文本。
     *
     * <p>实现要点：空内容和超过 1000 字符都拒绝；成功返回可直接写入 XML 的内容。
     *
     * @param value 查询或查复内容文本，最长 1000 字符。
     * @param code 校验失败错误码。
     * @param message 校验失败时返回的中文说明。
     *
     * @return 返回去空白后的内容。
     */
    private String requireContent(String value, String code, String message) {
        String text = value == null ? "" : value.trim();
        if (text.isEmpty() || text.length() > 1000) {
            throw new BusinessValidationException(code, message);
        }
        return text;
    }

    /**
     * 比较两个可空对象是否相等。
     *
     * <p>实现要点：空值参与比较，避免原查询字段为空时误判一致。
     *
     * @param left 待比较的左值，可为空。
     * @param right 待比较的右值，可为空。
     *
     * @return 相等返回 true。
     */
    private List<PublicControlExtensionInfo> buildExtensions(
        List<PublicControlExtensionRequest> rows
    ) {
        List<PublicControlExtensionInfo> result =
            new ArrayList<PublicControlExtensionInfo>();
        if (rows == null || rows.isEmpty()) {
            return result;
        }
        if (rows.size() > 100) {
            throw new BusinessValidationException(
                "EXTENSION_LIMIT_EXCEEDED",
                "扩展属性最多填写 100 项"
            );
        }
        for (PublicControlExtensionRequest row : rows) {
            if (row == null) {
                throw new BusinessValidationException(
                    "EXTENSION_INFO_INVALID",
                    "扩展属性不能为空行"
                );
            }
            String name = row.getName() == null ? "" : row.getName().trim();
            String value = row.getValue() == null ? "" : row.getValue().trim();
            if (name.isEmpty() || name.length() > 150) {
                throw new BusinessValidationException(
                    "EXTENSION_NAME_INVALID",
                    "扩展属性名长度必须为 1 至 150"
                );
            }
            if (value.isEmpty() || value.length() > 2000) {
                throw new BusinessValidationException(
                    "EXTENSION_VALUE_INVALID",
                    "扩展属性值长度必须为 1 至 2000"
                );
            }
            PublicControlExtensionInfo info = new PublicControlExtensionInfo();
            info.setName(name);
            info.setValue(value);
            result.add(info);
        }
        return result;
    }

    private boolean equals(Object left, Object right) {
        return left == null ? right == null : left.equals(right);
    }
}
