package com.finance.billsim.domain;

import lombok.Data;

/**
 * 承兑到期票据历史行为文件中的申请人或应答人信息。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存文件编码所需的参与方字段；是否为非直接业务主体、账户类型和开户行代码由解析服务判定。
 * <p><b>结构说明：</b>核心字段包括渠道代码、直接业务主体参与者代码、非直接业务主体名称/统一识别代码、识别类型、票据账户号、银行账号和开户行参与者代码。
 * <p><b>关键不变量：</b>直接业务主体识别代码必须优先取参与者代码；非直接业务主体字段只在命中企业客户主数据时填写。
 */
@Data
public class HistoryPartyInfo {
    private String channelCode;
    private String participantCode;
    private String identifier;
    private String nonDirectName;
    private String nonDirectIdentifier;
    private String distType;
    private String ticketAccountNo;
    private String bankAccountName;
    private String bankAccountNo;
    private String openBankParticipantCode;

    /**
     * 判断当前参与方是否已解析出非直接业务主体信息。
     *
     * <p>实现要点：只要名称、统一识别代码或账户信息任一存在，就按非直接业务主体编码。
     *
     * @return 存在非直接业务主体信息时返回 true。
     */
    public boolean hasNonDirectInfo() {
        return notBlank(nonDirectName)
            || notBlank(nonDirectIdentifier)
            || notBlank(ticketAccountNo)
            || notBlank(bankAccountNo);
    }

    /**
     * 判断字符串是否有实际内容。
     *
     * @param value 待判断的字符串。
     * @return 非空且去除空白后仍有内容时返回 true。
     */
    private boolean notBlank(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
