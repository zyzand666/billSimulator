package com.finance.billsim.web;

import com.fasterxml.jackson.annotation.JsonAlias;
import java.math.BigDecimal;
import java.util.List;

/**
 * 自由组合式场景造票单步流转动作定义。
 *
 * <p>用于 {@code presetCode = COMPOSABLE_RECIPE} 或通过自然语言许愿解析生成的有序编排步骤列表，
 * 每一步均严格通过真实 CPES 协议报文或单票时空机执行。
 */
public class ScenarioRecipeStep {
    /**
     * 步骤类型：
     * <ul>
     *   <li>{@code ENDORSE}：连续背书转让（NES.006）</li>
     *   <li>{@code BACK_ENDORSE}：回头背书闭环（DRAWER_RETURN / PRIOR_ENDORSER_RETURN / ACCEPTOR_RETURN / MULTI_LOOP）</li>
     *   <li>{@code SPLIT}：多次拆包交易（1~20 次，支持背书/质押/贴现/混合与母票剥洋葱/子票级联深拆）</li>
     *   <li>{@code PLEDGE}：质押申请与签收（NES.009）</li>
     *   <li>{@code PLEDGE_RELEASE}：质押解除与签收（NES.010）</li>
     *   <li>{@code FREEZE}：司法冻结登记（CIM.023 ST01 → RS03）</li>
     *   <li>{@code DISCOUNT_BUYOUT}：买断式贴现（NES.007 BC08，可选 tradeReady 优先交给银行持有）</li>
     *   <li>{@code DISCOUNT_REPO}：回购式贴现（NES.007 BC09，默认自动打开回购赎回窗口）</li>
     *   <li>{@code TIME_WARP}：单票时空机调期（不动全局营业日）</li>
     *   <li>{@code DISHONOR}：到期提示付款并模拟承兑人拒付（NES.011 → SU01，激活追索地图）</li>
     * </ul>
     */
    @JsonAlias("type")
    private String stepType;

    /** ENDORSE / BACK_ENDORSE：背书手数（1~5，默认 2）。 */
    private Integer hops;

    /** BACK_ENDORSE：回头类型（DRAWER_RETURN / PRIOR_ENDORSER_RETURN / ACCEPTOR_RETURN / MULTI_LOOP）。 */
    private String backEndorseType;

    /** SPLIT：拆包次数（1~20，默认 3）。 */
    private Integer splitCount;

    /** SPLIT：拆包业务类型（MIXED / ENDORSEMENT / PLEDGE / DISCOUNT）。 */
    private String splitBusinessType;

    /** SPLIT：拆包拓扑模式（REMAINDER_CHAIN / CASCADE_CHILD）。 */
    private String splitMode;

    /** SPLIT：可选自定义每笔拆出金额列表（元）。 */
    private List<BigDecimal> splitAmounts;

    /** SPLIT：可选逐笔拆包业务类型序列。 */
    private List<String> splitOperations;

    /** DISCOUNT_BUYOUT / DISCOUNT_REPO / SPLIT：贴现年利率（小数，如 0.024）。 */
    private BigDecimal discountRate;

    /** DISCOUNT_BUYOUT / DISCOUNT_REPO / SPLIT：结算方式（ST02 FOP 默认 / ST01 DVP）。 */
    private String settlementMode;

    /** DISCOUNT_BUYOUT：是否优先交给直连银行持有（方便后续转贴现/再贴现）。 */
    private Boolean tradeReady;

    /** DISCOUNT_REPO：贴现后是否自动用时空机打开回购赎回窗口（默认 true）。 */
    private Boolean openRepoWindow;

    /** TIME_WARP：相对当前营业日的到期日偏移天数（1=明日T-1，0=今日，-1=已逾期1天）。 */
    private Integer dueOffsetDays;

    /** TIME_WARP：可选整体平移天数。 */
    private Integer deltaDays;

    /** TIME_WARP：可选回购开放日偏移天数。 */
    private Integer repoOpenOffsetDays;

    /** TIME_WARP：可选回购截止日偏移天数。 */
    private Integer repoDueOffsetDays;

    /** TIME_WARP：调期后是否立刻触发单票到期提示付款。 */
    private Boolean triggerPromptPayment;

    /** TIME_WARP：调期后是否立刻触发单票回购逾期解押。 */
    private Boolean triggerRepoMaturity;

    public String getStepType() {
        return stepType;
    }

    public void setStepType(String stepType) {
        this.stepType = stepType;
    }

    public Integer getHops() {
        return hops;
    }

    public void setHops(Integer hops) {
        this.hops = hops;
    }

    public String getBackEndorseType() {
        return backEndorseType;
    }

    public void setBackEndorseType(String backEndorseType) {
        this.backEndorseType = backEndorseType;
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

    public List<BigDecimal> getSplitAmounts() {
        return splitAmounts;
    }

    public void setSplitAmounts(List<BigDecimal> splitAmounts) {
        this.splitAmounts = splitAmounts;
    }

    public List<String> getSplitOperations() {
        return splitOperations;
    }

    public void setSplitOperations(List<String> splitOperations) {
        this.splitOperations = splitOperations;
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

    public Boolean getTradeReady() {
        return tradeReady;
    }

    public void setTradeReady(Boolean tradeReady) {
        this.tradeReady = tradeReady;
    }

    public Boolean getOpenRepoWindow() {
        return openRepoWindow;
    }

    public void setOpenRepoWindow(Boolean openRepoWindow) {
        this.openRepoWindow = openRepoWindow;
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
}
