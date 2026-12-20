package com.finance.billsim.web;

/**
 * 单票时空机调期请求 DTO。
 */
public class SingleBillTimeWarpRequest {
    /** 票据主档 ID（与 packageNo 二选一，优先 packageNo 整包一致性调整）。 */
    private Long billId;
    /** 30 位 CPES 票据包号。 */
    private String packageNo;
    /** 调期模式：SET_DUE_OFFSET（默认）/ SHIFT_DAYS / EXACT_DATES。 */
    private String mode;
    /** 当 mode=SET_DUE_OFFSET 时，目标到期日相对当前营业日偏移天数（1=明日T-1，0=今日到期，-1=逾期1天）。 */
    private Integer dueOffsetDays;
    /** 当 mode=SHIFT_DAYS 时，整体平移天数（负数代表往前推近到期日）。 */
    private Integer deltaDays;
    /** 当 mode=EXACT_DATES 时的目标出票日（yyyy-MM-dd，可选）。 */
    private String targetIssueDate;
    /** 当 mode=EXACT_DATES 时的目标到期日（yyyy-MM-dd）。 */
    private String targetDueDate;
    /** 若存在有效 BC09 回购式贴现，可选同步设置回购开放日偏移（相对当前营业日）。 */
    private Integer repoOpenOffsetDays;
    /** 若存在有效 BC09 回购式贴现，可选同步设置回购截止日偏移（相对当前营业日）。 */
    private Integer repoDueOffsetDays;
    /** 调期后若已到期，是否立刻针对本票执行单票到期自动提示付款。 */
    private Boolean triggerPromptPayment;
    /** 调期后若回购贴现已逾期，是否立刻针对本票执行单票回购到期解押。 */
    private Boolean triggerRepoMaturity;
    /** 操作来源（WEB_UI / SCENARIO_FACTORY / AI_MCP / AI_CLI）。 */
    private String operatorSource;

    public Long getBillId() {
        return billId;
    }

    public void setBillId(Long billId) {
        this.billId = billId;
    }

    public String getPackageNo() {
        return packageNo;
    }

    public void setPackageNo(String packageNo) {
        this.packageNo = packageNo;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public Integer getDueOffsetDays() {
        return dueOffsetDays;
    }

    public void setDueOffsetDays(Integer dueOffsetDays) {
        this.dueOffsetDays = dueOffsetDays;
    }

    public Integer getDeltaDays() {
        return deltaDays;
    }

    public void setDeltaDays(Integer deltaDays) {
        this.deltaDays = deltaDays;
    }

    public String getTargetIssueDate() {
        return targetIssueDate;
    }

    public void setTargetIssueDate(String targetIssueDate) {
        this.targetIssueDate = targetIssueDate;
    }

    public String getTargetDueDate() {
        return targetDueDate;
    }

    public void setTargetDueDate(String targetDueDate) {
        this.targetDueDate = targetDueDate;
    }

    public Integer getRepoOpenOffsetDays() {
        return repoOpenOffsetDays;
    }

    public void setRepoOpenOffsetDays(Integer repoOpenOffsetDays) {
        this.repoOpenOffsetDays = repoOpenOffsetDays;
    }

    public Integer getRepoDueOffsetDays() {
        return repoDueOffsetDays;
    }

    public void setRepoDueOffsetDays(Integer repoDueOffsetDays) {
        this.repoDueOffsetDays = repoDueOffsetDays;
    }

    public Boolean getTriggerPromptPayment() {
        return triggerPromptPayment;
    }

    public void setTriggerPromptPayment(Boolean triggerPromptPayment) {
        this.triggerPromptPayment = triggerPromptPayment;
    }

    public Boolean getTriggerRepoMaturity() {
        return triggerRepoMaturity;
    }

    public void setTriggerRepoMaturity(Boolean triggerRepoMaturity) {
        this.triggerRepoMaturity = triggerRepoMaturity;
    }

    public String getOperatorSource() {
        return operatorSource;
    }

    public void setOperatorSource(String operatorSource) {
        this.operatorSource = operatorSource;
    }
}
