package com.finance.billsim.web;

import java.util.Map;

/**
 * 创建混沌工程故障注入规则的请求载荷。
 */
public class ChaosRuleCreateRequest {
    private String ruleName;
    private String direction;
    private String faultType;
    private String targetChannelCode;
    private Long targetWorkstationId;
    private String targetPackageNo;
    private String messageCodePattern;
    private Map<String, Object> config;
    private Integer ttlSeconds;
    private Integer maxHits;
    private String triggerSource;
    private String remark;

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

    public Map<String, Object> getConfig() {
        return config;
    }

    public void setConfig(Map<String, Object> config) {
        this.config = config;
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
}
