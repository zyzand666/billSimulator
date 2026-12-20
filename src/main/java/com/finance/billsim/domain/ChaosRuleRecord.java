package com.finance.billsim.domain;

import java.time.LocalDateTime;

/**
 * 混沌工程故障注入规则持久化记录（对应 {@code sim_chaos_rule}）。
 *
 * <p><b>职责契约：</b>保存单条混沌规则的方向、故障类型、强制作用域、参数 JSON、TTL 过期时间、
 * 命中上限与当前状态，供混沌引擎匹配、自动熔断和前端管理台展示使用。
 */
public class ChaosRuleRecord {
    private Long id;
    private String ruleName;
    private String direction;
    private String faultType;
    private String ruleStatus;
    private String targetChannelCode;
    private Long targetWorkstationId;
    private String targetPackageNo;
    private String messageCodePattern;
    private String configJson;
    private Integer ttlSeconds;
    private Integer maxHits;
    private Integer hitCount;
    private LocalDateTime expiresAt;
    private String triggerSource;
    private String remark;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getRuleName() {
        return ruleName;
    }

    public void setRuleName(String ruleName) {
        this.ruleName = ruleName;
    }

    public String getDirection() {
        return direction;
    }

    public void setDirection(String direction) {
        this.direction = direction;
    }

    public String getFaultType() {
        return faultType;
    }

    public void setFaultType(String faultType) {
        this.faultType = faultType;
    }

    public String getRuleStatus() {
        return ruleStatus;
    }

    public void setRuleStatus(String ruleStatus) {
        this.ruleStatus = ruleStatus;
    }

    public String getTargetChannelCode() {
        return targetChannelCode;
    }

    public void setTargetChannelCode(String targetChannelCode) {
        this.targetChannelCode = targetChannelCode;
    }

    public Long getTargetWorkstationId() {
        return targetWorkstationId;
    }

    public void setTargetWorkstationId(Long targetWorkstationId) {
        this.targetWorkstationId = targetWorkstationId;
    }

    public String getTargetPackageNo() {
        return targetPackageNo;
    }

    public void setTargetPackageNo(String targetPackageNo) {
        this.targetPackageNo = targetPackageNo;
    }

    public String getMessageCodePattern() {
        return messageCodePattern;
    }

    public void setMessageCodePattern(String messageCodePattern) {
        this.messageCodePattern = messageCodePattern;
    }

    public String getConfigJson() {
        return configJson;
    }

    public void setConfigJson(String configJson) {
        this.configJson = configJson;
    }

    public Integer getTtlSeconds() {
        return ttlSeconds;
    }

    public void setTtlSeconds(Integer ttlSeconds) {
        this.ttlSeconds = ttlSeconds;
    }

    public Integer getMaxHits() {
        return maxHits;
    }

    public void setMaxHits(Integer maxHits) {
        this.maxHits = maxHits;
    }

    public Integer getHitCount() {
        return hitCount;
    }

    public void setHitCount(Integer hitCount) {
        this.hitCount = hitCount;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(LocalDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public String getTriggerSource() {
        return triggerSource;
    }

    public void setTriggerSource(String triggerSource) {
        this.triggerSource = triggerSource;
    }

    public String getRemark() {
        return remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
