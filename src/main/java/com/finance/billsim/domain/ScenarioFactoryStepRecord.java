package com.finance.billsim.domain;

import java.time.LocalDateTime;

/**
 * 场景造票工厂单步执行明细领域对象。
 */
public class ScenarioFactoryStepRecord {
    private Long id;
    private Long runId;
    private Integer stepOrder;
    private String stepCode;
    private String stepName;
    private String stepStatus;
    private Integer proxySigned;
    private Long targetBillId;
    private String subrangeText;
    private Long messageInstanceId;
    private Long businessCaseId;
    private String detailMessage;
    private Long elapsedMs;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getRunId() {
        return runId;
    }

    public void setRunId(Long runId) {
        this.runId = runId;
    }

    public Integer getStepOrder() {
        return stepOrder;
    }

    public void setStepOrder(Integer stepOrder) {
        this.stepOrder = stepOrder;
    }

    public String getStepCode() {
        return stepCode;
    }

    public void setStepCode(String stepCode) {
        this.stepCode = stepCode;
    }

    public String getStepName() {
        return stepName;
    }

    public void setStepName(String stepName) {
        this.stepName = stepName;
    }

    public String getStepStatus() {
        return stepStatus;
    }

    public void setStepStatus(String stepStatus) {
        this.stepStatus = stepStatus;
    }

    public Integer getProxySigned() {
        return proxySigned;
    }

    public void setProxySigned(Integer proxySigned) {
        this.proxySigned = proxySigned;
    }

    public Long getTargetBillId() {
        return targetBillId;
    }

    public void setTargetBillId(Long targetBillId) {
        this.targetBillId = targetBillId;
    }

    public String getSubrangeText() {
        return subrangeText;
    }

    public void setSubrangeText(String subrangeText) {
        this.subrangeText = subrangeText;
    }

    public Long getMessageInstanceId() {
        return messageInstanceId;
    }

    public void setMessageInstanceId(Long messageInstanceId) {
        this.messageInstanceId = messageInstanceId;
    }

    public Long getBusinessCaseId() {
        return businessCaseId;
    }

    public void setBusinessCaseId(Long businessCaseId) {
        this.businessCaseId = businessCaseId;
    }

    public String getDetailMessage() {
        return detailMessage;
    }

    public void setDetailMessage(String detailMessage) {
        this.detailMessage = detailMessage;
    }

    public Long getElapsedMs() {
        return elapsedMs;
    }

    public void setElapsedMs(Long elapsedMs) {
        this.elapsedMs = elapsedMs;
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
