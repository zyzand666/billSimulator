package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Service;

/**
 * 业务消息、虚拟机构和票据包流水号生成。
 *
 * <p><b>职责契约：</b>业务边界：本类协调业务编号生成，不参与票据状态、报文幂等或 Outbox 事务；
 * 编号由 {@link SequenceSource} 按号段分配，业务事务不再长期持有序列行锁。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `DATE`、`BILL_PACKAGE_SEQUENCE_PREFIX`、
 * `BILL_PACKAGE_SEQUENCE_LIMIT`、`BILL_PACKAGE_CHECK_DIGIT`、`sequenceSource`、`properties`、
 * `clock`、`nextMessageId`；主要入口包括 `MessageIdService`、`nextExchangeMessageId`、
 * `nextVirtualBMessageId`、`nextParticipantAMessageId`、`nextBillPackageNo`。
 * <p><b>关键不变量：</b>同一业务编号在进程重启或事务回滚间允许空洞，但不得重复。
 */
@Service
public class MessageIdService {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final String BILL_PACKAGE_SEQUENCE_PREFIX = "BILL_PACKAGE_";
    private static final long BILL_PACKAGE_SEQUENCE_LIMIT = 99_999_999L;
    private static final char BILL_PACKAGE_CHECK_DIGIT = '0';

    private final SequenceSource sequenceSource;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;

    /**
     * 构造 `MessageIdService` 并保存运行期协作者。注入内容包括：业务编号序列来源、机构配置和统一业务时钟。
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param sequenceSource 业务编号序列来源。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“MessageIdService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     */
    public MessageIdService(
        SequenceSource sequenceSource,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider
    ) {
        this.sequenceSource = sequenceSource;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
    }

    /**
     * 生成`ExchangeMessageId`，使用持久化序列和当前业务日期保证跨进程唯一性。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String nextExchangeMessageId() {
        return nextMessageId(
            properties.getExchangeChannelCode(),
            properties.getExchangeParticipantCode(),
            "EXCHANGE_MESSAGE"
        );
    }

    /**
     * 生成`VirtualBMessageId`，使用持久化序列和当前业务日期保证跨进程唯一性。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String nextVirtualBMessageId() {
        return nextMessageId(
            properties.getParticipantB().getChannelCode(),
            properties.getParticipantB().getParticipantCode(),
            "VIRTUAL_B_MESSAGE"
        );
    }

    /**
     * 生成`ParticipantAMessageId`，使用持久化序列和当前业务日期保证跨进程唯一性。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String nextParticipantAMessageId() {
        return nextMessageId(
            properties.getParticipantA().getChannelCode(),
            properties.getParticipantA().getParticipantCode(),
            "PARTICIPANT_A_MESSAGE"
        );
    }

    /**
     * 按指定渠道和机构参与者生成一条业务报文标识号。
     *
     * <p>实现要点：用于查询查复等由非固定机构发起的管理端模拟报文；号段名称包含渠道代码，
     * 保证同一渠道内跨请求单调递增，同时避免与机构 A/B 的固定号段混用。
     *
     * @param channelCode 6 位业务办理渠道代码。
     * @param participantCode 9 位机构参与者代码。
     *
     * @return 返回符合 33 位规则的报文标识号。
     */
    public String nextChannelMessageId(String channelCode, String participantCode) {
        return nextMessageId(
            channelCode,
            participantCode,
            channelSequenceName(channelCode, participantCode)
        );
    }

    /**
     * 按渠道和参与者选择报文号序列，避免同一渠道的不同生成入口发生编号碰撞。
     *
     * <p>实现要点：机构 A、机构 B 复用各自既有序列；其他渠道按渠道代码区分序列。
     * 这样 `nextParticipantAMessageId`、`nextVirtualBMessageId` 与按渠道生成的报文号
     * 不会在相同日期产生相同流水。
     *
     * @param channelCode 6 位业务办理渠道代码。
     * @param participantCode 9 位机构参与者代码。
     *
     * @return 返回序列名称。
     */
    private String channelSequenceName(String channelCode, String participantCode) {
        String participant = participantCode == null ? null : participantCode.trim();
        if (participant != null
            && participant.equals(properties.getParticipantA().getParticipantCode())) {
            return "PARTICIPANT_A_MESSAGE";
        }
        if (participant != null
            && participant.equals(properties.getParticipantB().getParticipantCode())) {
            return "VIRTUAL_B_MESSAGE";
        }
        return "CHANNEL_MESSAGE_" + channelCode;
    }

    /**
     * 生成`BillPackageNo`，使用持久化序列和当前业务日期保证跨进程唯一性。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param typeIdentifier 类型相关主体识别代码。
     * @param paymentSystemBankCode 付款systembank代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String nextBillPackageNo(char typeIdentifier, String paymentSystemBankCode) {
        if (typeIdentifier != '5' && typeIdentifier != '6') {
            throw new IllegalArgumentException("票据种类标识必须为 5 或 6");
        }
        if (paymentSystemBankCode == null || !paymentSystemBankCode.matches("\\d{12}")) {
            throw new IllegalArgumentException("出票人开户行支付系统行号必须为 12 位数字");
        }
        LocalDate registrationDate = businessDateProvider.currentDate();
        String date = DATE.format(registrationDate);
        String sequenceName = BILL_PACKAGE_SEQUENCE_PREFIX + date;
        // 号段由独立连接分配，序列行锁只在此处短暂持有，不随出票业务事务提交而长期占用。
        long value = sequenceSource.next(sequenceName);
        if (value < 1 || value > BILL_PACKAGE_SEQUENCE_LIMIT) {
            throw new IllegalStateException("票据包当日流水号超出 8 位范围");
        }
        return typeIdentifier
            + paymentSystemBankCode
            + date
            + String.format("%08d", value)
            + BILL_PACKAGE_CHECK_DIGIT;
    }

    /**
     * 生成`MessageId`，使用持久化序列和当前业务日期保证跨进程唯一性。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     * @param sequenceName sequence名称字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String nextMessageId(String channelCode, String participantCode, String sequenceName) {
        long value = sequenceSource.next(sequenceName);
        String sequence = String.format("%010d", value);
        if (sequence.length() != 10) {
            throw new IllegalStateException("仿真流水号已超过 10 位");
        }
        return channelCode + participantCode
            + DATE.format(businessDateProvider.currentDate()) + sequence;
    }
}
