package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import org.springframework.stereotype.Component;

/**
 * 公共控制查询查复的参与者和渠道校验器。
 *
 * <p><b>职责契约：</b>业务边界：本类只校验 6 位渠道代码、9 位机构参与者代码及其有效性，
 * 返回可安全写入 Qryr/Rspnr 的参与者；不生成报文、不访问 Outbox。
 * <p><b>结构说明：</b>先检查运行配置中的机构 A、机构 B、静态对手，再检查业务主体
 * 机构参与者主数据；内部标记统一复用 {@link SimulatorProperties}。
 * <p><b>关键不变量：</b>票交所自身不能作为查询方或查复方；渠道与机构参与者必须成对匹配。
 */
@Component
public class PublicControlParticipantResolver {
    private final SimulatorProperties properties;
    private final BusinessSubjectMapper subjectMapper;

    /**
     * 构造参与者校验器并保存运行配置和主数据接口。
     *
     * <p>实现要点：只保存依赖引用，构造过程不读取数据库。
     *
     * @param properties 仿真器运行配置。
     * @param subjectMapper 业务主体主数据查询接口。
     */
    public PublicControlParticipantResolver(
        SimulatorProperties properties,
        BusinessSubjectMapper subjectMapper
    ) {
        this.properties = properties;
        this.subjectMapper = subjectMapper;
    }

    /**
     * 校验并返回一对渠道/机构参与者。
     *
     * <p>实现要点：先做格式校验，再匹配运行配置和业务主体主数据；任一条件不满足时抛出
     * `QUERY_PARTICIPANT_INVALID`，错误说明中包含调用方给出的角色标签。
     *
     * @param channelCode 6 位业务办理渠道代码。
     * @param participantCode 9 位机构参与者代码。
     * @param roleLabel 查询方/查复方等中文角色说明。
     *
     * @return 返回已校验的参与者及内部/外部标记。
     */
    public PublicControlParticipant require(
        String channelCode,
        String participantCode,
        String roleLabel
    ) {
        String channel = trim(channelCode);
        String participant = trim(participantCode);
        if (!channel.matches("[0-9]{6}") || !participant.matches("[0-9]{9}")) {
            throw invalid(roleLabel, "渠道代码必须为 6 位数字，机构参与者代码必须为 9 位数字");
        }
        if (channel.equals(properties.getExchangeChannelCode())) {
            throw invalid(roleLabel, "票交所不能作为查询方或查复方");
        }
        if (matches(properties.getParticipantA(), channel, participant)
            || matches(properties.getParticipantB(), channel, participant)
            || matchesCounterparty(channel, participant)) {
            return new PublicControlParticipant(
                channel,
                participant,
                properties.isInternalSimulatedTarget(channel)
            );
        }
        BranchParticipantRecord branch = subjectMapper.findBranch(channel, participant);
        if (branch == null || !isActive(branch.getBranchStatus())) {
            throw invalid(roleLabel, "渠道与机构参与者不存在或已停用");
        }
        return new PublicControlParticipant(
            channel,
            participant,
            properties.isInternalSimulatedTarget(channel)
        );
    }

    /**
     * 按渠道代码校验并返回一个可代表该渠道发送公共控制报文的参与者。
     *
     * <p>实现要点：证书绑定通知的报文体没有机构参与者代码，只需要一个 9 位参与者代码参与
     * 报文标识号生成；优先使用运行配置中的机构 A、机构 B、静态对手，其次取业务主体主数据中
     * 该渠道下按参与者代码排序的首个有效机构。渠道没有登记参与者时返回稳定错误码，
     * 避免用渠道代码拼接伪参与者。
     *
     * @param channelCode 6 位业务办理渠道代码。
     * @param roleLabel 渠道角色说明，用于错误提示。
     *
     * @return 返回已校验的渠道和参与者。
     */
    public PublicControlParticipant requireChannel(
        String channelCode,
        String roleLabel
    ) {
        String channel = trim(channelCode);
        if (!channel.matches("[0-9]{6}")) {
            throw invalid(roleLabel, "渠道代码必须为 6 位数字");
        }
        if (channel.equals(properties.getExchangeChannelCode())) {
            throw invalid(roleLabel, "票交所（000000）不能作为" + roleLabel);
        }
        if (matches(properties.getParticipantA(), channel, null)) {
            return configured(channel, properties.getParticipantA());
        }
        if (matches(properties.getParticipantB(), channel, null)) {
            return configured(channel, properties.getParticipantB());
        }
        if (properties.getCounterparties() != null) {
            for (SimulatorProperties.Participant counterparty
                : properties.getCounterparties().values()) {
                if (channel.equals(trim(counterparty.getChannelCode()))) {
                    return configured(channel, counterparty);
                }
            }
        }
        for (BranchParticipantRecord branch : subjectMapper.findBranches()) {
            if (channel.equals(trim(branch.getBusinessChannelCode()))
                && isActive(branch.getBranchStatus())) {
                return new PublicControlParticipant(
                    channel,
                    trim(branch.getParticipantCode()),
                    properties.isInternalSimulatedTarget(channel)
                );
            }
        }
        com.finance.billsim.domain.BusinessChannelRecord registered =
            subjectMapper.findChannel(channel);
        if (registered != null && isActive(registered.getChannelStatus())) {
            return new PublicControlParticipant(
                channel,
                "000000000",
                properties.isInternalSimulatedTarget(channel)
            );
        }
        throw invalid(roleLabel, "渠道没有登记可用的机构参与者");
    }

    /**
     * 用配置中的参与机构组装已校验参与者。
     *
     * <p>实现要点：参与者代码取配置值并去空白；内部标记统一复用运行配置，保证页面提示和
     * Outbox 路由一致。
     *
     * @param channelCode 6 位渠道代码。
     * @param participant 配置中的参与机构。
     *
     * @return 返回已校验的渠道和参与者。
     */
    private PublicControlParticipant configured(
        String channelCode,
        SimulatorProperties.Participant participant
    ) {
        return new PublicControlParticipant(
            channelCode,
            trim(participant.getParticipantCode()),
            properties.isInternalSimulatedTarget(channelCode)
        );
    }

    /**
     * 判断配置中的参与机构是否与渠道、参与者代码匹配。
     *
     * <p>实现要点：空配置直接返回 false；渠道和参与者必须同时相等，避免跨渠道误匹配；
     * {@code participantCode} 为空时只比较渠道，供证书绑定按渠道解析参与者使用。
     *
     * @param configured 配置中的参与机构。
     * @param channelCode 6 位渠道代码。
     * @param participantCode 9 位机构参与者代码；为空时只比较渠道。
     *
     * @return 匹配返回 true。
     */
    private boolean matches(
        SimulatorProperties.Participant configured,
        String channelCode,
        String participantCode
    ) {
        return configured != null
            && channelCode.equals(trim(configured.getChannelCode()))
            && (participantCode == null
                || participantCode.equals(trim(configured.getParticipantCode())));
    }

    /**
     * 判断静态对手配置中是否存在匹配的渠道和机构参与者。
     *
     * <p>实现要点：同一渠道可能有多个机构参与者，必须逐个比较参与者代码，
     * 不能只按渠道代码命中。
     *
     * @param channelCode 6 位渠道代码。
     * @param participantCode 9 位机构参与者代码。
     *
     * @return 匹配返回 true。
     */
    private boolean matchesCounterparty(String channelCode, String participantCode) {
        if (properties.getCounterparties() == null) {
            return false;
        }
        for (SimulatorProperties.Participant counterparty
            : properties.getCounterparties().values()) {
            if (matches(counterparty, channelCode, participantCode)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 判断机构参与者状态是否有效。
     *
     * <p>实现要点：兼容历史数据中的 ACTIVE 和规范代码 ST01；其他值视为停用。
     *
     * @param status 机构参与者状态。
     *
     * @return 有效返回 true。
     */
    private boolean isActive(String status) {
        return "ACTIVE".equals(status) || "ST01".equals(status);
    }

    /**
     * 构造参与者校验失败异常。
     *
     * <p>实现要点：使用稳定错误码 `QUERY_PARTICIPANT_INVALID`，说明中保留角色和原因，
     * 便于页面或调用方定位是查询方还是查复方。
     *
     * @param roleLabel 查询方/查复方等中文角色说明。
     * @param reason 具体失败原因。
     *
     * @return 返回业务校验异常。
     */
    private BusinessValidationException invalid(String roleLabel, String reason) {
        return new BusinessValidationException(
            "QUERY_PARTICIPANT_INVALID",
            roleLabel + "无效：" + reason
        );
    }

    /**
     * 去除字符串首尾空白，空值转为空串。
     *
     * <p>实现要点：统一处理 null，避免调用方重复判空。
     *
     * @param value 待处理字符串。
     *
     * @return 返回去空白后的字符串。
     */
    private String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
