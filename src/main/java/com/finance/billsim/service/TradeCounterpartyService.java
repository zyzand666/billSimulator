package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.TradeQuoteRecord;
import com.finance.billsim.persistence.mapper.TradeMapper;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

/**
 * 交易对手虚拟应答及权属更新。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `tradeMapper`、`inboundMessageService`、`messageIdService`、`headerFactory`、`headerCodec`、`xmlWriter`、`properties`、`clock`；主要入口包括 `TradeCounterpartyService`、`respond`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class TradeCounterpartyService {
    private final TradeMapper tradeMapper;
    private final TradeSupportService tradeSupportService;
    private final InboundMessageService inboundMessageService;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final TransportHeaderCodec headerCodec;
    private final SimulatorXmlWriter xmlWriter;
    private final SimulatorProperties properties;
    private final Clock clock;

    public TradeCounterpartyService(
        TradeMapper tradeMapper,
        TradeSupportService tradeSupportService,
        @Lazy InboundMessageService inboundMessageService,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        TransportHeaderCodec headerCodec,
        SimulatorXmlWriter xmlWriter,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.tradeMapper = tradeMapper;
        this.tradeSupportService = tradeSupportService;
        this.inboundMessageService = inboundMessageService;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.headerCodec = headerCodec;
        this.xmlWriter = xmlWriter;
        this.properties = properties;
        this.clock = clock;
    }

    public InboundResult respond(
        MessageRecord application,
        BusinessCaseRecord businessCase,
        boolean accepted
    ) {
        TradeQuoteRecord quote =
            tradeMapper.findQuoteByApplicationMessageId(application.getId());
        if (quote == null) {
            throw new BusinessValidationException("TRADE_QUOTE_NOT_FOUND", "交易报价不存在");
        }
        String lastSender = quote.getLastSenderBranch() != null
            ? quote.getLastSenderBranch()
            : quote.getSellerBranch();
        boolean responderIsBuyer = quote.getSellerBranch().equals(lastSender);
        String responderBranch = responderIsBuyer ? quote.getBuyerBranch() : quote.getSellerBranch();
        String responderUser = responderIsBuyer ? quote.getBuyerUser() : quote.getSellerUser();
        if (responderUser == null || responderUser.trim().isEmpty()) {
            responderUser = tradeSupportService.resolveActiveTrader(responderBranch);
        }
        String responderChannel = tradeSupportService.channelForParticipant(responderBranch);
        if (responderChannel == null || responderChannel.trim().isEmpty()) {
            responderChannel = properties.getParticipantB().getChannelCode();
        }
        String responseMessageId;
        if (properties.getParticipantA().getChannelCode().equals(responderChannel)) {
            responseMessageId = messageIdService.nextParticipantAMessageId();
        } else if (properties.getParticipantB().getChannelCode().equals(responderChannel)) {
            responseMessageId = messageIdService.nextVirtualBMessageId();
        } else {
            responseMessageId = messageIdService.nextChannelMessageId(
                responderChannel,
                responderBranch
            );
        }
        String originalMsgId = quote.getForwardMessageId() != null
            && !quote.getForwardMessageId().isEmpty()
            ? quote.getForwardMessageId()
            : application.getMessageId();
        String body = xmlWriter.ces011(
            responseMessageId,
            LocalDateTime.now(clock),
            originalMsgId,
            application.getMessageCreatedAt(),
            quote.getQuoteId(),
            quote.getBusinessType(),
            responderBranch,
            responderUser,
            accepted
        );
        TransportHeader header = headerFactory.outgoing(
            "CES.011.002",
            responseMessageId,
            responderChannel,
            properties.getExchangeChannelCode(),
            responderChannel,
            properties.getExchangeChannelCode(),
            "U"
        );
        return inboundMessageService.handle(
            headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8))
        );
    }
}
