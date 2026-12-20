package com.finance.billsim.web;

import java.math.BigDecimal;
import java.util.List;

/**
 * 场景造票工厂执行请求 DTO。
 */
public class ScenarioFactoryRequest {
    /** 预置模板代码，如 READY_SPLITTABLE_BILL / SPLIT_MULTI_ENDORSE / COMPOSABLE_RECIPE（自由组合）。 */
    private String presetCode;
    /** 可选自然语言许愿造票文本（如“出3张50万银票，背书2手，回头票，拆包3笔，明日到期”）。 */
    private String wishText;
    /** 批量造票张数（1~20，默认 1）。 */
    private Integer quantity;
    /** 是否仅解析/预演而不真正落库造票（默认 false）。 */
    private Boolean dryRun;
    /** 自由组合式有序流转步骤列表（配合 COMPOSABLE_RECIPE 使用）。 */
    private List<ScenarioRecipeStep> steps;
    /** 可选自定义演练名称。 */
    private String runName;
    /** 票据类型：AC01（银票/财票，默认）或 AC02（商票）。 */
    private String billType;
    /** 票面总金额（元），默认 100000.00。 */
    private BigDecimal amount;
    /** 是否可拆分：1 可拆分（默认），0 不可拆分。 */
    private String splitFlag;
    /** 距当前营业日的初始到期天数，默认 90 天（1~180）。 */
    private Integer tenorDays;
    /** 外部协同模式：INTERNAL_BUILD_HANDOFF / PROXY_AUTO_SIGN / WAIT_REAL_EXTERNAL / INTERNAL_ONLY。 */
    private String externalPolicy;
    /** 外部终态同步模式：STOP_BEFORE_LAST_SIGN / SYNC_FINAL_CIM025 / SILENT_PROXY。 */
    private String externalSyncMode;
    /** 目标外部渠道号（6 位），为空时按策略自动选择或纯内场运行。 */
    private String targetChannelCode;
    /** 可选目标外部企业票据账号（不填时自动挑选该渠道下首个有效企业）。 */
    private String targetParticipantCode;
    /** 可选出票人渠道、账号或模糊名称关键字。 */
    private String drawerChannelCode;
    private String drawerParticipantCode;
    private String drawerKeyword;
    /** 可选承兑人渠道、账号或模糊名称关键字。 */
    private String acceptorChannelCode;
    private String acceptorParticipantCode;
    private String acceptorKeyword;
    /** 可选收票人（首手收款人）渠道、账号或模糊名称关键字。 */
    private String payeeChannelCode;
    private String payeeParticipantCode;
    private String payeeKeyword;
    /** 背书手数（对 SPLIT_MULTI_ENDORSE / DISHONORED_FOR_RECOURSE / DUE_TOMORROW_PROMPT 生效，默认 2）。 */
    private Integer endorseHops;
    /** 拆包比例列表（百分比，如 [40, 60] 或金额拆分，默认按 40% / 60% 拆分）。 */
    private List<BigDecimal> splitAmounts;
    /** 自定义拆包次数（对 CUSTOM_MULTI_SPLIT 生效，1~20，默认 10）。 */
    private Integer splitCount;
    /** 拆包交易业务类型（对 CUSTOM_MULTI_SPLIT 生效）：MIXED(混合轮转，默认) / ENDORSEMENT(背书拆包) / PLEDGE(质押拆包) / DISCOUNT(贴现拆包)。 */
    private String splitBusinessType;
    /** 拆包拓扑模式（对 CUSTOM_MULTI_SPLIT 生效）：REMAINDER_CHAIN(母票连续拆包，默认) / CASCADE_CHILD(子票级联多级深拆)。 */
    private String splitMode;
    /** 可选逐笔拆包业务序列（如 ["ENDORSEMENT","PLEDGE","DISCOUNT"]），未传时按 splitBusinessType 自动生成。 */
    private List<String> splitOperations;
    /** 回头票类型（对 BACK_ENDORSEMENT_LOOP 生效）：DRAWER_RETURN(出票人回头，默认) / PRIOR_ENDORSER_RETURN(前手回头) / ACCEPTOR_RETURN(承兑人回头) / MULTI_LOOP(多次循环回头)。 */
    private String backEndorseType;
    /** 贴现年利率（小数，如 0.025 表示 2.5%）。 */
    private BigDecimal discountRate;
    /** 贴现/提示付款结算方式：ST02（FOP，默认，周末节假日可用）或 ST01（DVP）。 */
    private String settlementMode;
    /** 可选自动认领到的本机工作站 ID（对接 V64 智能分流）。 */
    private Long claimWorkstationId;
    /** 触发来源：WEB_UI / AI_MCP / AI_CLI / AI_API。 */
    private String triggerSource;

    public String getPresetCode() {
        return presetCode;
    }

    public void setPresetCode(String presetCode) {
        this.presetCode = presetCode;
    }

    public String getRunName() {
        return runName;
    }

    public void setRunName(String runName) {
        this.runName = runName;
    }

    public String getBillType() {
        return billType;
    }

    public void setBillType(String billType) {
        this.billType = billType;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public String getSplitFlag() {
        return splitFlag;
    }

    public void setSplitFlag(String splitFlag) {
        this.splitFlag = splitFlag;
    }

    public Integer getTenorDays() {
        return tenorDays;
    }

    public void setTenorDays(Integer tenorDays) {
        this.tenorDays = tenorDays;
    }

    public String getExternalPolicy() {
        return externalPolicy;
    }

    public void setExternalPolicy(String externalPolicy) {
        this.externalPolicy = externalPolicy;
    }

    public String getExternalSyncMode() {
        return externalSyncMode;
    }

    public void setExternalSyncMode(String externalSyncMode) {
        this.externalSyncMode = externalSyncMode;
    }

    public String getTargetChannelCode() {
        return targetChannelCode;
    }

    public void setTargetChannelCode(String targetChannelCode) {
        this.targetChannelCode = targetChannelCode;
    }

    public String getTargetParticipantCode() {
        return targetParticipantCode;
    }

    public void setTargetParticipantCode(String targetParticipantCode) {
        this.targetParticipantCode = targetParticipantCode;
    }

    public String getDrawerChannelCode() {
        return drawerChannelCode;
    }

    public void setDrawerChannelCode(String drawerChannelCode) {
        this.drawerChannelCode = drawerChannelCode;
    }

    public String getDrawerParticipantCode() {
        return drawerParticipantCode;
    }

    public void setDrawerParticipantCode(String drawerParticipantCode) {
        this.drawerParticipantCode = drawerParticipantCode;
    }

    public String getAcceptorChannelCode() {
        return acceptorChannelCode;
    }

    public void setAcceptorChannelCode(String acceptorChannelCode) {
        this.acceptorChannelCode = acceptorChannelCode;
    }

    public String getAcceptorParticipantCode() {
        return acceptorParticipantCode;
    }

    public void setAcceptorParticipantCode(String acceptorParticipantCode) {
        this.acceptorParticipantCode = acceptorParticipantCode;
    }

    public Integer getEndorseHops() {
        return endorseHops;
    }

    public void setEndorseHops(Integer endorseHops) {
        this.endorseHops = endorseHops;
    }

    public List<BigDecimal> getSplitAmounts() {
        return splitAmounts;
    }

    public void setSplitAmounts(List<BigDecimal> splitAmounts) {
        this.splitAmounts = splitAmounts;
    }

    public Integer getSplitCount() {
        return splitCount;
    }

    public void setSplitCount(Integer splitCount) {
        this.splitCount = splitCount;
    }

    public String getSplitBusinessType() {
        return splitBusinessType;
    }

    public void setSplitBusinessType(String splitBusinessType) {
        this.splitBusinessType = splitBusinessType;
    }

    public String getSplitMode() {
        return splitMode;
    }

    public void setSplitMode(String splitMode) {
        this.splitMode = splitMode;
    }

    public List<String> getSplitOperations() {
        return splitOperations;
    }

    public void setSplitOperations(List<String> splitOperations) {
        this.splitOperations = splitOperations;
    }

    public String getBackEndorseType() {
        return backEndorseType;
    }

    public void setBackEndorseType(String backEndorseType) {
        this.backEndorseType = backEndorseType;
    }

    public BigDecimal getDiscountRate() {
        return discountRate;
    }

    public void setDiscountRate(BigDecimal discountRate) {
        this.discountRate = discountRate;
    }

    public String getSettlementMode() {
        return settlementMode;
    }

    public void setSettlementMode(String settlementMode) {
        this.settlementMode = settlementMode;
    }

    public Long getClaimWorkstationId() {
        return claimWorkstationId;
    }

    public void setClaimWorkstationId(Long claimWorkstationId) {
        this.claimWorkstationId = claimWorkstationId;
    }

    public String getTriggerSource() {
        return triggerSource;
    }

    public void setTriggerSource(String triggerSource) {
        this.triggerSource = triggerSource;
    }

    public String getWishText() {
        return wishText;
    }

    public void setWishText(String wishText) {
        this.wishText = wishText;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public Boolean getDryRun() {
        return dryRun;
    }

    public void setDryRun(Boolean dryRun) {
        this.dryRun = dryRun;
    }

    public List<ScenarioRecipeStep> getSteps() {
        return steps;
    }

    public void setSteps(List<ScenarioRecipeStep> steps) {
        this.steps = steps;
    }

    public String getDrawerKeyword() {
        return drawerKeyword;
    }

    public void setDrawerKeyword(String drawerKeyword) {
        this.drawerKeyword = drawerKeyword;
    }

    public String getAcceptorKeyword() {
        return acceptorKeyword;
    }

    public void setAcceptorKeyword(String acceptorKeyword) {
        this.acceptorKeyword = acceptorKeyword;
    }

    public String getPayeeChannelCode() {
        return payeeChannelCode;
    }

    public void setPayeeChannelCode(String payeeChannelCode) {
        this.payeeChannelCode = payeeChannelCode;
    }

    public String getPayeeParticipantCode() {
        return payeeParticipantCode;
    }

    public void setPayeeParticipantCode(String payeeParticipantCode) {
        this.payeeParticipantCode = payeeParticipantCode;
    }

    public String getPayeeKeyword() {
        return payeeKeyword;
    }

    public void setPayeeKeyword(String payeeKeyword) {
        this.payeeKeyword = payeeKeyword;
    }
}
