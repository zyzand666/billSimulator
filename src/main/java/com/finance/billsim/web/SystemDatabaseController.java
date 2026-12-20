package com.finance.billsim.web;

import com.finance.billsim.service.DatabaseCompatibilityService;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 数据库兼容性只读诊断接口。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责请求绑定、管理查询或服务调用，不直接访问数据库，也不替代服务层执行金额、状态和权属校验。
 * <p><b>结构说明：</b>对外 HTTP 动作包括 `SystemDatabaseController`、`database`；返回对象直接决定管理端可观察的数据结构。
 * <p><b>关键不变量：</b>HTTP 层不得吞掉业务错误码；请求参数和服务返回值必须保持可追踪。
 */
@RestController
@RequestMapping("/api/system")
public class SystemDatabaseController {
    private final DatabaseCompatibilityService compatibilityService;

    /**
     * 构造 `SystemDatabaseController` 并保存运行期协作者。注入内容包括：compatibility业务组件，用于完成对应的校验、编排或持久化
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param compatibilityService compatibility业务组件，用于完成对应的校验、编排或持久化。
     */
    public SystemDatabaseController(
        DatabaseCompatibilityService compatibilityService
    ) {
        this.compatibilityService = compatibilityService;
    }

    /**
     * 处理 `database` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    @GetMapping("/database")
    public Map<String, Object> database() {
        return compatibilityService.status();
    }
}
