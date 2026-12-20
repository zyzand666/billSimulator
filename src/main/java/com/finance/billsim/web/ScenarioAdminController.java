package com.finance.billsim.web;

import com.finance.billsim.domain.ScenarioRuleRecord;
import com.finance.billsim.service.ScenarioService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 仿真场景规则查询、创建和启停 API。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责请求绑定、管理查询或服务调用，不直接访问数据库，也不替代服务层执行金额、状态和权属校验。
 * <p><b>结构说明：</b>对外 HTTP 动作包括 `ScenarioAdminController`、`list`、`create`、`setEnabled`；返回对象直接决定管理端可观察的数据结构。
 * <p><b>关键不变量：</b>HTTP 层不得吞掉业务错误码；请求参数和服务返回值必须保持可追踪。
 */
@RestController
@RequestMapping("/api/scenarios")
public class ScenarioAdminController {
    private final ScenarioService scenarioService;

    /**
     * 构造 `ScenarioAdminController` 并保存运行期协作者。注入内容包括：场景业务组件，用于完成对应的校验、编排或持久化
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param scenarioService 场景业务组件，用于完成对应的校验、编排或持久化。
     */
    public ScenarioAdminController(ScenarioService scenarioService) {
        this.scenarioService = scenarioService;
    }

    /**
     * 处理 `list` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回场景规则记录结果列表；空集合表示查询成功但无匹配记录。
     */
    @GetMapping
    public List<ScenarioRuleRecord> list() {
        return scenarioService.list();
    }

    /**
     * 处理 `create` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param rule 需要新增或更新的场景规则。
     *
     * @return 返回读取、创建或更新后的 `ScenarioRuleRecord` 记录。
     */
    @PostMapping
    public ScenarioRuleRecord create(@RequestBody ScenarioRuleRecord rule) {
        return scenarioService.create(rule);
    }

    /**
     * 响应 `setEnabled` 管理操作，调用业务服务改变审批或场景规则状态。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param id 业务记录数据库主键。
     * @param value 待规范化、拼接或编码的输入值。
     */
    @PostMapping("/{id}/enabled")
    public void setEnabled(
        @PathVariable("id") Long id,
        @RequestParam("value") boolean value
    ) {
        scenarioService.setEnabled(id, value);
    }
}
