package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.PublicControlExtensionInfo;
import com.finance.billsim.protocol.PublicControlXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.web.PublicControlExtensionRequest;
import com.finance.billsim.web.PublicControlFreeFormatRequest;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 管理端 CCM.008.002 自由格式上行报文构造器。
 *
 * <p><b>职责契约：</b>业务边界：本类把页面或联调请求转换为符合 up/CCM.008.002 XSD 的
 * 上行报文，并交给统一入站流程；地址、正文、附件、扩展属性、CIM001 确认和点对点转发
 * 全部由 {@link Ccm008FreeFormatService} 按公共控制分册口径处理。
 * <p><b>结构说明：</b>核心协作者包括 XML 组装器、报文头工厂、报文头编解码、统一入站服务、
 * 报文标识号生成和运行配置；本类不直接写 Outbox。
 * <p><b>关键不变量：</b>构造的上行报文必须由发起渠道自己的报文头发出；管理端不预判广播、
 * 附件扩展名等业务规则，避免绕过失败 CIM001 的统一处理；报文标识号仍按 33 位规则生成。
 */
@Service
public class PublicControlFreeFormatAdminService {
    private static final String CCM008 = "CCM.008.002";
    private static final String PLACEHOLDER_PARTICIPANT = "000000000";

    private final PublicControlXmlWriter xmlWriter;
    private final SimulatorProperties properties;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final InboundMessageService inboundMessageService;
    private final MessageIdService messageIdService;
    private final Clock clock;

    /**
     * 构造管理端自由格式构造器并保存运行期协作者。
     *
     * <p>实现要点：只保存 XML、报文头、入站、主数据和配置组件，构造器不访问数据库。
     *
     * @param xmlWriter 公共控制 XML 组装器。
     * @param properties 仿真器运行配置。
     * @param headerFactory 191 字节报文头工厂。
     * @param headerCodec 报文头编解码器。
     * @param inboundMessageService 统一入站处理服务。
     * @param messageIdService 报文标识号生成组件。
     * @param clock 统一业务时钟。
     */
    public PublicControlFreeFormatAdminService(
        PublicControlXmlWriter xmlWriter,
        SimulatorProperties properties,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        InboundMessageService inboundMessageService,
        MessageIdService messageIdService,
        Clock clock
    ) {
        this.xmlWriter = xmlWriter;
        this.properties = properties;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.inboundMessageService = inboundMessageService;
        this.messageIdService = messageIdService;
        this.clock = clock;
    }

    /**
     * 构造发起渠道上行 CCM008 并交给统一入站流程。
     *
     * <p>实现要点：先校验请求和两个 6 位渠道代码，再按发起渠道解析一个 9 位参与者用于生成
     * 33 位报文标识号；`Sndr/BrId` 保留请求值，缺省时不伪造参与者。报文头
     * `SenderID=发起渠道`、`ReceiverID=000000`、`OrigSender=发起渠道`、`OrigReceiver=000000`。
     *
     * <p>失败语义：请求为空、渠道格式非法时抛出 `FREE_FORMAT_REQUEST_INVALID`；
     * 业务校验失败不在这里抛出，而是由入站处理器生成失败 CIM001 并返回 `REJECTED`。
     *
     * @param request 管理端自由格式请求。
     *
     * @return 返回统一入站处理结果。
     */
    public InboundResult submit(PublicControlFreeFormatRequest request) {
        if (request == null) {
            throw new BusinessValidationException(
                "FREE_FORMAT_REQUEST_INVALID",
                "自由格式信息请求不能为空"
            );
        }
        String senderChannel = requireChannel(
            request.getSenderChannelCode(),
            "发起方"
        );
        String receiverChannel = requireChannel(
            request.getReceiverChannelCode(),
            "接收方"
        );
        String messageParticipant = resolveMessageParticipant(
            request.getSenderParticipantCode()
        );
        String messageId = messageIdService.nextChannelMessageId(
            senderChannel,
            messageParticipant
        );
        String xml = xmlWriter.ccm008Up(
            messageId,
            LocalDateTime.now(clock),
            senderChannel,
            trim(request.getSenderParticipantCode()),
            receiverChannel,
            trim(request.getReceiverParticipantCode()),
            request.getContent(),
            request.getAttachmentBase64(),
            trim(request.getFileSuffix()),
            buildExtensions(request.getExtensions())
        );
        TransportHeader header = headerFactory.outgoing(
            CCM008,
            messageId,
            senderChannel,
            properties.getExchangeChannelCode(),
            senderChannel,
            receiverChannel,
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, xml.getBytes(StandardCharsets.UTF_8))
        );
    }

    /**
     * 校验管理端提交的 6 位渠道代码。
     *
     * <p>实现要点：空值和非 6 位数字都拒绝，错误码固定为 `FREE_FORMAT_REQUEST_INVALID`，
     * 避免管理端构造出无法定位发起方或接收方的报文头。
     *
     * @param value 渠道代码文本。
     * @param roleLabel 中文角色说明。
     *
     * @return 返回去空白后的 6 位渠道代码。
     */
    private String requireChannel(String value, String roleLabel) {
        String text = trim(value);
        if (text == null || !text.matches("[0-9]{6}")) {
            throw new BusinessValidationException(
                "FREE_FORMAT_REQUEST_INVALID",
                roleLabel + "渠道代码必须为 6 位数字"
            );
        }
        return text;
    }

    /**
     * 解析用于生成 33 位报文标识号的 9 位机构参与者代码。
     *
     * <p>实现要点：`Sndr/BrId` 明确填写 9 位机构参与者时使用该值；为空、`0` 或全 0 时使用
     * `000000000`，表示渠道级报文；1—8 位非 `0` 值直接拒绝，避免报文标识号参与者段
     * 与报文体不一致。
     *
     * @param requestedParticipant 请求中的发起方参与者代码，可为空。
     *
     * @return 返回用于报文标识号的 9 位参与者代码。
     */
    private String resolveMessageParticipant(String requestedParticipant) {
        String requested = trim(requestedParticipant);
        if (requested == null || "0".equals(requested) || requested.matches("0+")) {
            return PLACEHOLDER_PARTICIPANT;
        }
        if (!requested.matches("[0-9]{9}")) {
            throw new BusinessValidationException(
                "FREE_FORMAT_PARTICIPANT_INVALID",
                "发起方参与者代码必须为 9 位数字或 0"
            );
        }
        return requested;
    }

    /**
     * 把管理端扩展属性行转换为 XML 组装对象，保留提交顺序。
     *
     * <p>实现要点：空行直接跳过；属性名和值不做长度或空值裁剪，交给统一入站业务校验，
     * 这样失败时仍能通过失败 CIM001 暴露具体原因。
     *
     * @param rows 管理端提交的扩展属性行。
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
        if (rows.size() > 100) {
            throw new BusinessValidationException(
                "EXTENSION_LIMIT_EXCEEDED",
                "扩展属性最多填写 100 项"
            );
        }
        for (PublicControlExtensionRequest row : rows) {
            if (row == null) {
                continue;
            }
            String name = trim(row.getName());
            if (name == null || name.length() > 150) {
                throw new BusinessValidationException(
                    "FREE_FORMAT_EXTENSION_INVALID",
                    "扩展属性名长度必须为 1—150 字符"
                );
            }
            PublicControlExtensionInfo extension = new PublicControlExtensionInfo();
            extension.setName(name);
            extension.setValue(row.getValue());
            result.add(extension);
        }
        return result;
    }

    /**
     * 去除字符串首尾空白，空字符串转为 null。
     *
     * <p>实现要点：统一处理 null 和空白，避免管理端请求中的空白影响报文标识号或字段输出。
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
}
