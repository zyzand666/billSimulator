package com.finance.billsim.domain;

import java.time.LocalDateTime;

/**
 * 场景造票工厂运行记录领域对象。
 */
public class ScenarioFactoryRunRecord {
    private Long id;
    private String presetCode;
    private String runName;
    private String runStatus;
    private String externalPolicy;
    private String externalSyncMode;
    private String targetChannelCode;
    private Long claimWorkstationId;
    private String packageNo;
    private Long rootBillId;
    private String requestJson;
    private String summaryJson;
    private String errorMessage;
    private String triggerSource;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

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

    public String getRunStatus() {
        return runStatus;
    }

    public void setRunStatus(String runStatus) {
        this.runStatus = runStatus;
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

    public Long getClaimWorkstationId() {
        return claimWorkstationId;
    }

    public void setClaimWorkstationId(Long claimWorkstationId) {
        this.claimWorkstationId = claimWorkstationId;
    }

    public String getPackageNo() {
        return packageNo;
    }

    public void setPackageNo(String packageNo) {
        this.packageNo = packageNo;
    }

    public Long getRootBillId() {
        return rootBillId;
    }

    public void setRootBillId(Long rootBillId) {
        this.rootBillId = rootBillId;
    }

    public String getRequestJson() {
        return requestJson;
    }

    public void setRequestJson(String requestJson) {
        this.requestJson = requestJson;
    }

    public String getSummaryJson() {
        return summaryJson;
    }

    public void setSummaryJson(String summaryJson) {
        this.summaryJson = summaryJson;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public String getTriggerSource() {
        return triggerSource;
    }

    public void setTriggerSource(String triggerSource) {
        this.triggerSource = triggerSource;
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
