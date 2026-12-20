package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.protocol.TransportHeader;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.stereotype.Component;

/**
 * 根据机构和方向构造 191 字节下行报文头。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `clock`、`properties`、`participantType`；主要入口包括 `TransportHeaderFactory`、`outgoing`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Component
public class TransportHeaderFactory {
    private final Clock clock;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;

    /**
     * 构造 `TransportHeaderFactory` 并保存运行期协作者。注入内容包括：统一业务时钟，测试可注入固定时间、properties对象，类型为 `SimulatorProperties`，作为“TransportHeaderFactory”处理的输入
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param clock 实际时间时钟，测试可注入固定时间。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“TransportHeaderFactory”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     */
    public TransportHeaderFactory(
        Clock clock,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider
    ) {
        this.clock = clock;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
    }

    /**
     * 组装下行传输头，写入方向、报文编号、发送/接收机构和原始报文关系。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageCode CPES 报文编号。
     * @param messageId 本次报文或传输消息的业务标识。
     * @param senderChannelCode 发送报文的渠道代码。
     * @param receiverChannelCode receiver相关 CPES 渠道代码。
     * @param originalSenderChannelCode originalsender相关 CPES 渠道代码。
     * @param originalReceiverChannelCode originalreceiver相关 CPES 渠道代码。
     * @param direction 报文方向，U 表示上行，D 表示下行。
     *
     * @return 返回已补齐时间、方向和关联信息的传输报文头。
     */
    public TransportHeader outgoing(
        String messageCode,
        String messageId,
        String senderChannelCode,
        String receiverChannelCode,
        String originalSenderChannelCode,
        String originalReceiverChannelCode,
        String direction
    ) {
        LocalDateTime now = LocalDateTime.now(clock);
        TransportHeader header = new TransportHeader();
        header.setBeginFlag("{H:");
        header.setVersionId("001");
        header.setSenderId(senderChannelCode);
        header.setReceiverId(receiverChannelCode);
        header.setOriginalSender(originalSenderChannelCode);
        header.setOriginalReceiver(originalReceiverChannelCode);
        header.setOriginalSendDate(businessDateProvider.currentDate());
        header.setOriginalSendTime(now.toLocalTime());
        header.setMessageType(messageCode);
        header.setTransportMessageId(messageId.substring(Math.max(0, messageId.length() - 20)));
        header.setTransportReferenceId("00000000000000000000");
        header.setDirection(direction);
        header.setPriority("3");
        header.setEncryptFlag("N");
        header.setOriginalSenderType(participantType(originalSenderChannelCode));
        header.setOriginalReceiverType(participantType(originalReceiverChannelCode));
        header.setReserve("       ");
        header.setEndFlag("}\r\n");
        return header;
    }

    /**
     * 根据渠道代码解析发送方或接收方参与者类型。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param channelCode CPES 参与机构渠道代码。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String participantType(String channelCode) {
        if (properties.getExchangeChannelCode().equals(channelCode)) {
            return " ";
        }
        if (properties.getParticipantA().getChannelCode().equals(channelCode)) {
            return properties.getParticipantA().getTypeCode();
        }
        if (properties.getParticipantB().getChannelCode().equals(channelCode)) {
            return properties.getParticipantB().getTypeCode();
        }
        return " ";
    }
}
