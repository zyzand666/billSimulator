package com.finance.billsim.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 企业客户主数据记录。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`businessChannelCode`、`socCode`、`customerName`、`subjectIdentifier`、`lccCode`、`leiCode`、`email`、`registeredAddress`、`businessAddress`等 27 个字段；字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class EnterpriseCustomerRecord {
    private Long id;
    private String businessChannelCode;
    private String socCode;
    private String customerName;
    private String subjectIdentifier;
    private String lccCode;
    private String leiCode;
    private String email;
    private String registeredAddress;
    private String businessAddress;
    private String customerScale;
    private String industryCode;
    private String agricultureFlag;
    private String greenFlag;
    private String customerType;
    private String technologyFlag;
    private String creditRating;
    private String ratingSubject;
    private LocalDate ratingDueDate;
    private String legalRepresentativeName;
    private String legalRepresentativeDocType;
    private String legalRepresentativeDocNo;
    private String customerStatus;
    private LocalDate reportedDate;
    private Long versionNo;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
