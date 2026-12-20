package com.finance.billsim.service;

import lombok.Value;

/**
 * 业务发起页面的机构参与者账户。
 *
 * <p><b>职责契约：</b>展示边界：本类保存 6 位渠道代码、9 位机构参与者代码、
 * 显示名称、内部渠道标记、企业统一社会信用代码和可选的可发起票据数，不包含企业票据账户明细。
 * <p><b>结构说明：</b>{@code channelCode} 和 {@code participantCode} 用于组装
 * NES 报文的 {@code AppBrId} 和 {@code PtcptId}；企业票据账户的
 * {@code participantCode} 保存账户识别码，{@code enterprise=true}，
 * {@code socialCode} 用于判断两个账户是否属于同一企业；按业务代码筛选发起账户时，
 * {@code eligibleBillCount} 返回该账户当前可发起该业务的票据张数，未按业务筛选时为空。
 * <p><b>关键不变量：</b>渠道和机构参与者必须来自有效主数据，内部标记只由运行配置决定。
 */
@Value
public class BusinessInitiationAccount {
    String channelCode;
    String participantCode;
    String displayName;
    boolean internal;
    boolean enterprise;
    String socialCode;
    boolean discountInvestor;
    Integer eligibleBillCount;

    /**
     * 构造不带贴入人标记与可发起票据计数的业务发起账户。
     *
     * @param channelCode 渠道代码。
     * @param participantCode 机构参与者或企业账户识别码。
     * @param displayName 页面展示名称。
     * @param internal 是否内部虚拟渠道。
     * @param enterprise 是否企业票据账户。
     * @param socialCode 企业统一社会信用代码，机构账户为空。
     */
    public BusinessInitiationAccount(
        String channelCode,
        String participantCode,
        String displayName,
        boolean internal,
        boolean enterprise,
        String socialCode
    ) {
        this(
            channelCode,
            participantCode,
            displayName,
            internal,
            enterprise,
            socialCode,
            false,
            null
        );
    }

    /**
     * 构造完整字段的业务发起账户。
     *
     * @param channelCode 渠道代码。
     * @param participantCode 机构参与者或企业账户识别码。
     * @param displayName 页面展示名称。
     * @param internal 是否内部虚拟渠道。
     * @param enterprise 是否企业票据账户。
     * @param socialCode 企业统一社会信用代码，机构账户为空。
     * @param discountInvestor 是否具备贴现贴入人资格（银行类金融机构或财务公司）。
     * @param eligibleBillCount 当前业务下可发起票据数量，可为空。
     */
    public BusinessInitiationAccount(
        String channelCode,
        String participantCode,
        String displayName,
        boolean internal,
        boolean enterprise,
        String socialCode,
        boolean discountInvestor,
        Integer eligibleBillCount
    ) {
        this.channelCode = channelCode;
        this.participantCode = participantCode;
        this.displayName = displayName;
        this.internal = internal;
        this.enterprise = enterprise;
        this.socialCode = socialCode;
        this.discountInvestor = discountInvestor;
        this.eligibleBillCount = eligibleBillCount;
    }

    /**
     * 复制当前账户并附加可发起票据数量。
     *
     * @param count 可发起票据数量。
     * @return 返回带计数的账户副本。
     */
    public BusinessInitiationAccount withEligibleBillCount(int count) {
        return new BusinessInitiationAccount(
            channelCode,
            participantCode,
            displayName,
            internal,
            enterprise,
            socialCode,
            discountInvestor,
            Integer.valueOf(count)
        );
    }
}
