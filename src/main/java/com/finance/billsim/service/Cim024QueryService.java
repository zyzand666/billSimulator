package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.Cim025Detail;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.persistence.mapper.ApprovalMapper;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.ParticipantReference;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * CIM.024 票据信息查询申请处理，并按 CIM.025 返回票据详细信息。
 *
 * <p><b>职责契约：</b>业务边界：本类校验查询主体、查询日期和查询种类，读取票据及质押关系，
 * 生成带处理结果的 CIM.025 应答；不修改票据状态，不产生业务案例。
 * <p><b>结构说明：</b>主要入口为 `supports`、`handle`；查询成功时下发完整票据快照但按规范
 * 不返回历史行为，查询失败时只返回 `BizCtrlInf`。
 * <p><b>关键不变量：</b>查询人必须是当前持票人或有效质权人；查询日期必须是当前业务日期；
 * 失败应答不得携带票据正文。
 */
@Service
public class Cim024QueryService implements MessageHandler {
    private final BusinessMapper businessMapper;
    private final ApprovalMapper approvalMapper;
    private final MessageMapper messageMapper;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final SimulatorXmlWriter xmlWriter;
    private final OutboxService outboxService;
    private final Cim025Assembler cim025Assembler;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造 CIM.024 查询处理器。
     *
     * @param businessMapper 票据查询接口。
     * @param approvalMapper 质押关系查询接口。
     * @param messageMapper 报文持久化接口。
     * @param messageRecorder 报文留痕组件。
     * @param messageIdService 报文标识生成器。
     * @param headerFactory 传输头工厂。
     * @param xmlWriter CIM.025 XML 组装器。
     * @param outboxService 下行发送队列。
     * @param cim025Assembler 票据详情组装器。
     * @param properties 模拟器配置。
     * @param businessDateProvider 业务日期提供者。
     * @param clock 统一业务时钟。
     */
    public Cim024QueryService(
        BusinessMapper businessMapper,
        ApprovalMapper approvalMapper,
        MessageMapper messageMapper,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        SimulatorXmlWriter xmlWriter,
        OutboxService outboxService,
        Cim025Assembler cim025Assembler,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.approvalMapper = approvalMapper;
        this.messageMapper = messageMapper;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.xmlWriter = xmlWriter;
        this.outboxService = outboxService;
        this.cim025Assembler = cim025Assembler;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
        this.clock = clock;
    }

    /**
     * 判断是否处理 CIM.024.001。
     *
     * @param messageCode CPES 报文编号。
     *
     * @return 命中时返回 true。
     */
    @Override
    public boolean supports(String messageCode) {
        return "CIM.024.001".equals(messageCode);
    }

    /**
     * 处理票据信息查询申请并生成 CIM.025 应答。
     *
     * <p>实现要点：校验查询人、查询日期和查询种类；成功时组装完整票据快照并清空历史行为，
     * 失败时只下发处理结果信息；外部渠道登记 Outbox，内部渠道只留痕。
     *
     * @param source 已持久化的查询申请报文。
     * @param request 解析后的查询字段。
     * @param originalMessageCode 原报文编号。
     *
     * @return 处理结果说明。
     */
    @Override
    @Transactional
    public String handle(
        MessageRecord source,
        ParsedXmlMessage request,
        String originalMessageCode
    ) {
        BillRecord bill = findBill(request);
        String failure = validate(source, request, bill);
        Cim025Detail detail = new Cim025Detail();
        if (failure == null) {
            detail = cim025Assembler.assemble(bill);
            // 规范：持有/质权票据明细查询不返回票据历史行为信息。
            detail.setHistory(Collections.emptyList());
            detail.setProcessCode(properties.getSuccessCode());
            detail.setProcessMessage("票据信息查询成功");
        } else {
            detail.setOmitDraft(true);
            detail.setProcessCode(properties.getFailureCode());
            detail.setProcessMessage(failure);
        }

        String targetChannel = source.getSenderChannelCode();
        String messageId = messageIdService.nextExchangeMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String xml = xmlWriter.cim025(
            messageId,
            now,
            source.getMessageId(),
            source.getMessageCreatedAt(),
            bill == null ? request.getPackageNo() : bill.getPackageNo(),
            request.getSubrange(),
            bill == null ? request.getPackageAmount() : bill.getFaceAmount(),
            bill == null ? request.getStandardAmount() : bill.getStandardAmount(),
            bill == null ? null : bill.getBillType(),
            bill == null ? null : bill.getBillSource(),
            bill == null ? null : bill.getIssueDate(),
            bill == null ? null : bill.getDueDate(),
            bill == null ? null : bill.getBillStatus(),
            bill == null ? null : bill.getCirculationFlag(),
            bill == null ? null : bill.getRiskStatus(),
            bill == null ? null : bill.getCurrentHolderChannelCode(),
            bill == null ? null : bill.getCurrentHolderParticipantIdentifier(),
            bill == null ? null : bill.getTransferabilityMark(),
            detail
        );
        TransportHeader header = headerFactory.outgoing(
            "CIM.025.001",
            messageId,
            properties.getExchangeChannelCode(),
            targetChannel,
            source.getSenderChannelCode(),
            targetChannel,
            "D"
        );
        boolean callback = properties.isExternalCallbackChannel(targetChannel);
        MessageRecord response = messageRecorder.recordGenerated(
            "CIM.025.001",
            xml,
            header,
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            null,
            "EXCHANGE",
            logicalDirection(targetChannel),
            callback ? "GENERATED" : "COMPLETED"
        );
        if (callback) {
            outboxService.enqueueToA(response, 1);
        }
        if (failure == null) {
            messageMapper.markProcessed(
                source.getId(),
                "COMPLETED",
                "BILL_DETAIL_QUERIED",
                properties.getSuccessCode(),
                null
            );
            return "bill detail queried";
        }
        messageMapper.markProcessed(
            source.getId(),
            "REJECTED",
            "BILL_DETAIL_QUERY_REJECTED",
            properties.getFailureCode(),
            null
        );
        return "rejected: " + failure;
    }

    /**
     * 按包号和子票区间定位票据。
     *
     * @param request 查询申请。
     *
     * @return 票据主档；未命中时返回 null。
     */
    private BillRecord findBill(ParsedXmlMessage request) {
        String packageNo = trim(request.getPackageNo());
        if (packageNo.isEmpty()) {
            return null;
        }
        Long[] range = parseSubrange(request.getSubrange());
        if (range == null) {
            return businessMapper.findBillByPackageNo(packageNo);
        }
        return businessMapper.findBillByPackageNoAndRange(
            packageNo,
            range[0],
            range[1]
        );
    }

    /**
     * 校验查询权限和查询日期。
     *
     * @param source 查询申请报文。
     * @param request 查询字段。
     * @param bill 票据主档。
     *
     * @return 失败说明；校验通过返回 null。
     */
    private String validate(
        MessageRecord source,
        ParsedXmlMessage request,
        BillRecord bill
    ) {
        if (bill == null) {
            return "票据不存在";
        }
        String queryType = trim(request.getBillQueryType());
        if (!"CQT01".equals(queryType) && !"CQT03".equals(queryType)) {
            return "不支持的查询种类：" + queryType;
        }
        LocalDate queryDate = request.getBillQueryDate();
        if (queryDate == null
            || !businessDateProvider.currentDate().equals(queryDate)) {
            return "查询日期必须为当前业务日期 "
                + businessDateProvider.currentDate();
        }
        ParticipantReference queryParty = request.getTradeQueryParty();
        if (queryParty == null || trim(queryParty.getChannelCode()).isEmpty()) {
            return "缺少查询人信息";
        }
        if (!trim(queryParty.getChannelCode()).equals(
            trim(source.getSenderChannelCode())
        )) {
            return "查询人与报文发送渠道不一致";
        }
        if ("CQT01".equals(queryType)) {
            if (!matches(
                queryParty,
                bill.getCurrentHolderChannelCode(),
                bill.getCurrentHolderParticipantCode(),
                bill.getCurrentHolderParticipantIdentifier()
            )) {
                return "查询人不是当前持票人";
            }
            return null;
        }
        java.util.List<PledgeRecord> activePledges = approvalMapper.findActivePledgesByPledgee(
            queryParty.getChannelCode(),
            queryParty.getIdentifier()
        );
        PledgeRecord pledge = null;
        if (activePledges != null) {
            for (PledgeRecord candidate : activePledges) {
                if (bill.getId().equals(candidate.getBillId())
                    || (candidate.getBillId() == null
                        && bill.getPackageNo().equals(candidate.getPackageNo()))) {
                    pledge = candidate;
                    break;
                }
            }
        }
        if (pledge == null) {
            return "查询人不是有效质权人或票据不存在有效质押关系";
        }
        return null;
    }

    /**
     * 判断查询人是否命中指定票据当事人。
     *
     * @param queryParty 查询人。
     * @param channelCode 当事人渠道。
     * @param participantCode 当事人参与者代码。
     * @param identifier 当事人主体识别代码。
     *
     * @return 命中时返回 true。
     */
    private boolean matches(
        ParticipantReference queryParty,
        String channelCode,
        String participantCode,
        String identifier
    ) {
        if (!trim(queryParty.getChannelCode()).equals(trim(channelCode))) {
            return false;
        }
        String queryIdentifier = trim(queryParty.getIdentifier());
        return !queryIdentifier.isEmpty()
            && (queryIdentifier.equals(trim(participantCode))
                || queryIdentifier.equals(trim(identifier)));
    }

    /**
     * 解析 25 位子票区间。
     *
     * @param subrange 子票区间文本。
     *
     * @return 起止序号；无法解析或为 0 时返回 null。
     */
    private Long[] parseSubrange(String subrange) {
        String text = trim(subrange);
        if (text.isEmpty() || "0".equals(text)) {
            return null;
        }
        String[] parts = text.split(",");
        if (parts.length != 2) {
            return null;
        }
        try {
            return new Long[] {
                Long.valueOf(parts[0].trim()),
                Long.valueOf(parts[1].trim())
            };
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    /**
     * 计算报文逻辑方向。
     *
     * @param targetChannel 接收渠道。
     *
     * @return 逻辑方向代码。
     */
    private String logicalDirection(String targetChannel) {
        if (properties.getParticipantA().getChannelCode().equals(targetChannel)) {
            return "EX_TO_A";
        }
        return properties.isExternalCallbackChannel(targetChannel)
            ? "EX_TO_EXT" : "EX_TO_B";
    }

    /**
     * 去除字符串首尾空白。
     *
     * @param value 原始值。
     *
     * @return 去空白后的值；null 返回空串。
     */
    private String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
