package com.finance.billsim.domain;

import java.time.LocalDateTime;

/**
 * 混沌工程故障命中审计事件记录（对应 {@code sim_chaos_event}）。
 *
 * <p><b>职责契约：</b>记录每次上行或下行混沌故障命中时的规则标识、报文实例、Outbox 任务、
 * 票据包号与动作摘要，用于事件审计流与实景因果泳道红标留痕。
 */
public class ChaosEventRecord {
    private Long id;
    private Long ruleId;
    private String ruleName;
    private String direction;
    private String faultType;
    private String channelCode;
    private Long workstationId;
    private String packageNo;
    private String messageCode;
    private Long messageInstanceId;
    private Long outboxTaskId;
    private String actionSummary;
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getRuleId() {
        return ruleId;
    }

    public void setRuleId(Long ruleId) {
        this.ruleId = ruleId;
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

    public String getChannelCode() {
        return channelCode;
    }

    public void setChannelCode(String channelCode) {
        this.channelCode = channelCode;
    }

    public Long getWorkstationId() {
        return workstationId;
    }

    public void setWorkstationId(Long workstationId) {
        this.workstationId = workstationId;
    }

    public String getPackageNo() {
        return packageNo;
    }

    public void setPackageNo(String packageNo) {
        this.packageNo = packageNo;
    }

    public String getMessageCode() {
        return messageCode;
    }

    public void setMessageCode(String messageCode) {
        this.messageCode = messageCode;
    }

    public Long getMessageInstanceId() {
        return messageInstanceId;
    }

    public void setMessageInstanceId(Long messageInstanceId) {
        this.messageInstanceId = messageInstanceId;
    }

    public Long getOutboxTaskId() {
        return outboxTaskId;
    }

    public void setOutboxTaskId(Long outboxTaskId) {
        this.outboxTaskId = outboxTaskId;
    }

    public String getActionSummary() {
        return actionSummary;
    }

    public void setActionSummary(String actionSummary) {
        this.actionSummary = actionSummary;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
