package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.GuaranteeRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.persistence.mapper.ApprovalMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.DiscountMapper;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 按票据关系和主数据解析 CIM.018/CIM.019 的通知目标渠道。
 *
 * <p><b>职责契约：</b>只做通知对象解析和去重，不修改票据、保证、质押、贴现或业务案例状态；
 * 解析结果由 {@link CommonNotificationService} 统一生成报文并落库。
 * <p><b>结构说明：</b>依赖保证/质押、贴现和机构主数据 Mapper，以及仿真机构配置；
 * 参与者代码优先按静态配置解析，未登记时回退到 `sim_branch` 的参与机构主数据。
 * <p><b>关键不变量：</b>不得把通知目标固定写死为机构 A、机构 B 或某个虚拟渠道；
 * 同一渠道只返回一次，空渠道不得进入结果。
 */
@Service
public class NotificationTargetResolver {
    private final ApprovalMapper approvalMapper;
    private final DiscountMapper discountMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final SimulatorProperties properties;

    /**
     * 构造通知目标解析器并保存主数据和业务关系协作者。
     *
     * <p>实现要点：只做依赖注入，不执行数据库或网络副作用。
     *
     * @param approvalMapper 保证、质押等审批关系持久化接口。
     * @param discountMapper 贴现关系持久化接口。
     * @param subjectMapper 机构参与者主数据持久化接口。
     * @param properties 仿真机构配置。
     */
    public NotificationTargetResolver(
        ApprovalMapper approvalMapper,
        DiscountMapper discountMapper,
        BusinessSubjectMapper subjectMapper,
        SimulatorProperties properties
    ) {
        this.approvalMapper = approvalMapper;
        this.discountMapper = discountMapper;
        this.subjectMapper = subjectMapper;
        this.properties = properties;
    }

    /**
     * 按参与者代码解析其业务办理渠道。
     *
     * <p>实现要点：先查静态仿真机构配置，再查 `sim_branch` 参与机构主数据；
     * 都未命中时返回调用方提供的回退渠道，避免通知目标丢失。
     *
     * @param participantCode 直接参与者代码。
     * @param fallbackChannel 未解析时使用的渠道。
     *
     * @return 返回解析出的业务办理渠道；无法解析时返回回退值。
     */
    public String channelForParticipant(String participantCode, String fallbackChannel) {
        if (participantCode == null || participantCode.trim().isEmpty()) {
            return fallbackChannel;
        }
        SimulatorProperties.Participant participant =
            properties.findByParticipantCode(participantCode);
        if (participant != null && participant.getChannelCode() != null) {
            return participant.getChannelCode();
        }
        BranchParticipantRecord branch =
            subjectMapper.findBranchByParticipantCode(participantCode);
        if (branch != null && branch.getBusinessChannelCode() != null) {
            return branch.getBusinessChannelCode();
        }
        return fallbackChannel;
    }

    /**
     * 读取票据当前生效质押的质权人渠道。
     *
     * <p>实现要点：按包号读取 `application_status=ACTIVE` 的质押记录；调用方在解冻等会清除
     * 质押关系的动作前先取值，避免更新后无法再定位质权人。
     *
     * @param packageNo 30 位 CPES 票据包号，用于定位当前生效质押关系。
     *
     * @return 返回质权人业务办理渠道；票据未质押或质押已解除时返回 `null`。
     */
    public String pledgeeChannel(String packageNo) {
        PledgeRecord pledge = approvalMapper.findActivePledgeForUpdate(packageNo);
        return pledge == null ? null : pledge.getPledgeeChannelCode();
    }

    /**
     * 读取票据最近一笔贴现关系。
     *
     * <p>实现要点：按主键倒序取最近一笔，不限制业务状态，保证清算失败时仍能追溯贴现行、
     * 保证增信行和贴现保证人等历史当事人。
     *
     * @param packageNo 30 位 CPES 票据包号，用于定位贴现关系。
     *
     * @return 返回最近一笔贴现记录；票据未贴现时返回 `null`。
     */
    public DiscountRecord latestDiscount(String packageNo) {
        return discountMapper.findLatestDiscountByPackage(packageNo);
    }

    /**
     * 计算票据到期前作废或已逾办理时限的通知对象。
     *
     * <p>实现要点：覆盖出票人、出票保证人、承兑人、承兑保证人和收款人；
     * 同一渠道只保留一次，空渠道不进入结果。
     *
     * @param bill 已锁定的票据快照，提供出票人、承兑人、收款人和保证关系。
     *
     * @return 返回去重后的通知渠道列表。
     *
     * @return 返回去重后的通知渠道列表。
     */
    public List<String> billPartyChannels(BillRecord bill) {
        List<String> channels = new ArrayList<String>();
        add(channels, bill.getDrawerChannelCode());
        add(channels, bill.getAcceptorChannelCode());
        add(channels, bill.getPayeeChannelCode());
        for (String guaranteeChannel : billGuaranteeChannels(bill)) {
            add(channels, guaranteeChannel);
        }
        return channels;
    }

    /**
     * 读取出票保证人和承兑保证人的渠道。
     *
     * <p>实现要点：AR01/AR03 只通知出票保证人和承兑保证人，不能把贴现保证等其他保证类型
     * 混入票据作废或逾期限制通知。保证人是否为出票/承兑保证按被保证人的业务办理渠道判断，
     * 同一保证人渠道只保留一次。
     *
     * @param bill 已锁定的票据快照，提供出票人、承兑人和包号。
     *
     * @return 返回去重后的出票/承兑保证人渠道列表。
     */
    public List<String> billGuaranteeChannels(BillRecord bill) {
        List<String> channels = new ArrayList<String>();
        for (GuaranteeRecord guarantee : approvalMapper.findActiveGuaranteesByPackage(
            bill.getPackageNo()
        )) {
            boolean drawerGuarantee = sameChannel(
                guarantee.getGuaranteedPartyChannelCode(),
                bill.getDrawerChannelCode()
            );
            boolean acceptorGuarantee = sameChannel(
                guarantee.getGuaranteedPartyChannelCode(),
                bill.getAcceptorChannelCode()
            );
            if (drawerGuarantee || acceptorGuarantee) {
                add(channels, guarantee.getGuarantorChannelCode());
            }
        }
        return channels;
    }

    /**
     * 比较两个渠道代码是否一致。
     *
     * <p>实现要点：空值与空值、空值与非空值都不视为一致，避免未登记的保证关系误命中
     * 出票人或承兑人。
     *
     * @param left 左侧渠道代码。
     * @param right 右侧渠道代码。
     *
     * @return 两边均非空且相等时返回 `true`。
     */
    private boolean sameChannel(String left, String right) {
        return left != null && left.equals(right);
    }

    /**
     * 计算票据逾期限制业务的通知对象。
     *
     * <p>实现要点：在出票人、出票保证人、承兑人、承兑保证人和收款人基础上，追加当前持票人
     * 和未解除质押的质权人；同一渠道只保留一次。
     *
     * @param bill 已锁定的票据快照，提供票据当事人、持票人和质押关系。
     *
     * @return 返回去重后的通知渠道列表。
     */
    public List<String> overdueChannels(BillRecord bill) {
        List<String> channels = billPartyChannels(bill);
        add(channels, bill.getCurrentHolderChannelCode());
        add(channels, pledgeeChannel(bill.getPackageNo()));
        return channels;
    }

    /**
     * 计算冻结/解冻通知对象：当前持票人和未解除质押的质权人。
     *
     * <p>实现要点：质权人渠道由调用方在更新质押关系前读取；两个渠道都为空时返回空列表，
     * 同一渠道只保留一次。
     *
     * @param bill 已锁定的票据快照，提供当前持票人渠道。
     * @param pledgeeChannel 冻结/解冻登记前读取到的质权人渠道，可为空。
     *
     * @return 返回去重后的通知渠道列表。
     */
    public List<String> holderAndPledgeeChannels(
        BillRecord bill,
        String pledgeeChannel
    ) {
        List<String> channels = new ArrayList<String>();
        add(channels, bill.getCurrentHolderChannelCode());
        add(channels, pledgeeChannel);
        return channels;
    }

    /**
     * 计算场务状态变更的通知对象：权属机构、库存机构和质权机构。
     *
     * <p>实现要点：仿真器未单独建模库存机构时，库存机构复用当前持票渠道；
     * 质权机构取未解除质押的质权人渠道。
     *
     * @param bill 已锁定的票据快照，提供持票人和质押关系。
     *
     * @return 返回去重后的通知渠道列表。
     */
    public List<String> custodyChannels(BillRecord bill) {
        List<String> channels = new ArrayList<String>();
        add(channels, bill.getCurrentHolderChannelCode());
        add(channels, pledgeeChannel(bill.getPackageNo()));
        return channels;
    }

    /**
     * 计算或有追偿通知对象：持票人以外的保证增信行、贴现行和贴现保证人。
     *
     * <p>实现要点：从最近一笔贴现关系读取三方渠道，并逐一排除当前持票人；没有贴现关系
     * 或三方都等于持票人时返回空列表，调用方不得回退为通知持票人。
     *
     * @param bill 已锁定的票据快照，提供包号和当前持票人渠道。
     *
     * @return 返回去重后的或有追偿通知渠道列表。
     */
    public List<String> contingentRecourseChannels(BillRecord bill) {
        List<String> channels = new ArrayList<String>();
        DiscountRecord discount = latestDiscount(bill.getPackageNo());
        if (discount == null) {
            return channels;
        }
        addIfDifferent(channels, discount.getGuaranteeEnhancerChannelCode(),
            bill.getCurrentHolderChannelCode());
        addIfDifferent(channels, discount.getInvestorChannelCode(),
            bill.getCurrentHolderChannelCode());
        addIfDifferent(channels, discount.getDiscountGuarantorChannelCode(),
            bill.getCurrentHolderChannelCode());
        return channels;
    }

    /**
     * 向列表追加非空且未重复的渠道。
     *
     * <p>实现要点：先去首尾空白再判重；空渠道直接忽略，保证通知服务不会收到非法目标。
     *
     * @param channels 目标渠道列表。
     * @param channel 待追加渠道。
     */
    private void add(List<String> channels, String channel) {
        if (channel == null || channel.trim().isEmpty()) {
            return;
        }
        String normalized = channel.trim();
        if (!channels.contains(normalized)) {
            channels.add(normalized);
        }
    }

    /**
     * 向列表追加非空、未重复且不等于排除渠道的目标。
     *
     * <p>实现要点：先按当前持票人排除，再复用普通追加的去重和空值保护。
     *
     * @param channels 目标渠道列表。
     * @param channel 待追加渠道。
     * @param excluded 需要排除的渠道，通常是当前持票人。
     */
    private void addIfDifferent(
        List<String> channels,
        String channel,
        String excluded
    ) {
        if (channel == null || channel.trim().isEmpty()) {
            return;
        }
        if (excluded != null && excluded.equals(channel.trim())) {
            return;
        }
        add(channels, channel);
    }

}
