package com.finance.billsim.web;

import java.time.LocalDate;
import lombok.Data;

/**
 * 人工生成批量文件请求。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责请求绑定、管理查询或服务调用，不直接访问数据库，也不替代服务层执行金额、状态和权属校验。
 * <p><b>结构说明：</b>对外 HTTP 动作包括 构造器；返回对象直接决定管理端可观察的数据结构。
 * <p><b>关键不变量：</b>HTTP 层不得吞掉业务错误码；请求参数和服务返回值必须保持可追踪。
 */
@Data
public class FileGenerationRequest {
    private String fileType;
    private LocalDate businessDate;
    private String reason;
    private boolean force;
}
