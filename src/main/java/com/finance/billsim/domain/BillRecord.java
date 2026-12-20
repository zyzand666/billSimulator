package com.finance.billsim.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * CPES 电票主档，保存金额、区间、状态、权属和参与机构信息。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化、传输及查询展示字段包括 `id`、`packageNo`、`rangeStartNo`、`rangeEndNo`、`originalPackageNo`、`parentBillId`、`mediaCode`、`billType`、`billSource`、`faceAmount`等 43 个字段；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class BillRecord {
    private Long id;
    private String packageNo;
    /** 反转票据包号（V71 写时物化列，支持三库通用 B-Tree 尾号索引检索）。 */
    private String packageNoRev;
    private Long rangeStartNo;
    private Long rangeEndNo;
    private String originalPackageNo;
    private Long parentBillId;
    private Long splitBusinessCaseId;
    /**
     * 拆出当前子票的父票据起始序号（查询字段，非表列）。
     *
     * <p>票据查询列表按 `parent_bill_id` 关联父票据带出，用于在对话链中还原拆票前的持有区间。
     */
    private Long parentRangeStartNo;
    /**
     * 拆出当前子票的父票据截止序号（查询字段，非表列）。
     *
     * <p>拆包只取原区间的低序号部分，剩余包的截止序号在整个生命周期内保持不变，
     * 因此该值与拆票发生时的父区间截止序号一致。
     */
    private Long parentRangeEndNo;
    private String mediaCode;
    private String billType;
    private String billSource;
    private BigDecimal faceAmount;
    private BigDecimal standardAmount;
    private LocalDate issueDate;
    private LocalDate dueDate;
    private String billStatus;
    private String circulationFlag;
    private String riskStatus;
    private String transferabilityMark;
    private String recourseScope;
    private String currentHolderParticipantCode;
    private String currentHolderParticipantIdentifier;
    private String currentHolderChannelCode;
    private String drawerParticipantCode;
    private String drawerParticipantIdentifier;
    private String drawerChannelCode;
    private String acceptorParticipantCode;
    private String acceptorParticipantIdentifier;
    private String acceptorChannelCode;
    private String payeeParticipantCode;
    private String payeeParticipantIdentifier;
    private String payeeChannelCode;
    private Integer splitFlag;
    private Integer frozenFlag;
    private Integer stopPaymentFlag;
    private Integer settledFlag;
    private Integer overdueFlag;
    private LocalDate overdueDate;
    private Long versionNo;
    private String previousCirculationFlag;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private String drawerName;
    private String acceptorName;
    private String payeeName;
    private String currentHolderName;
    /** 回头票物化/诊断字段（V71 写时物化列，直接读取零 N+1）。 */
    @JsonIgnore
    private Integer backEndorsedFlag;
    @JsonIgnore
    private Integer currentlyBackEndorsedFlag;
    private Boolean backEndorsed;
    private Boolean currentlyBackEndorsed;
    private String backEndorseType;
    private String backEndorseLabel;
    private Integer backEndorseCount;
    private String backEndorseLoopSummary;
    private String backEndorseLegalNotice;

    public void setBackEndorsedFlag(Integer backEndorsedFlag) {
        this.backEndorsedFlag = backEndorsedFlag;
        this.backEndorsed = backEndorsedFlag != null && backEndorsedFlag.intValue() == 1;
    }

    public void setCurrentlyBackEndorsedFlag(Integer currentlyBackEndorsedFlag) {
        this.currentlyBackEndorsedFlag = currentlyBackEndorsedFlag;
        this.currentlyBackEndorsed =
            currentlyBackEndorsedFlag != null && currentlyBackEndorsedFlag.intValue() == 1;
    }

    public void setBackEndorsed(Boolean backEndorsed) {
        this.backEndorsed = backEndorsed;
        this.backEndorsedFlag = Boolean.TRUE.equals(backEndorsed) ? 1 : 0;
    }

    public void setCurrentlyBackEndorsed(Boolean currentlyBackEndorsed) {
        this.currentlyBackEndorsed = currentlyBackEndorsed;
        this.currentlyBackEndorsedFlag = Boolean.TRUE.equals(currentlyBackEndorsed) ? 1 : 0;
    }
}
