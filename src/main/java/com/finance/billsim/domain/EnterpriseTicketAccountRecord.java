package com.finance.billsim.domain;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * 企业票据账户记录。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存数据库、Jackson 或内部调用传递的字段，通过 Lombok 提供访问器；跨字段金额、子票区间、状态和权属判断由业务服务统一完成。
 * <p><b>结构说明：</b>持久化/传输字段包括 `id`、`enterpriseId`、`businessChannelCode`、`accountNo`、`accountStatus`、`effectiveFrom`、`effectiveTo`；票据账户分页查询额外带出只读的 `enterpriseName`、`socCode`。字段默认值和必输性由 SQL 表结构、报文 XSD 或构造调用方共同保证。
 * <p><b>关键不变量：</b>金额和区间字段由服务层按 0.01 元单位校验，状态和权属不得由 DTO 自动推导。
 */
@Data
public class EnterpriseTicketAccountRecord {
    private Long id;
    private Long enterpriseId;
    private String businessChannelCode;
    private String accountNo;
    private String accountStatus;
    private LocalDateTime effectiveFrom;
    private LocalDateTime effectiveTo;
    /**
     * 所属企业名称（查询字段，非表列）。
     *
     * <p>票据账户分页查询按 `enterprise_id` 联表 `sim_enterprise_customer` 带出，只用于展示。
     */
    private String enterpriseName;
    /**
     * 所属企业统一社会信用代码（查询字段，非表列）。
     *
     * <p>与 `enterpriseName` 同一联表来源，用于在账户列表中定位企业主数据。
     */
    private String socCode;
}
