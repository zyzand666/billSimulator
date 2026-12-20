package com.finance.billsim.service;

import com.finance.billsim.domain.ScenarioRuleRecord;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 仿真场景规则查询、创建和启停。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `simulationMapper`、`isSupported`；主要入口包括 `ScenarioService`、`list`、`create`、`setEnabled`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class ScenarioService {
    private final SimulationMapper simulationMapper;

    /**
     * 构造 `ScenarioService` 并保存运行期协作者。注入内容包括：simulation持久化接口，用于读取或写入相关表
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param simulationMapper simulation持久化接口，用于读取或写入相关表。
     */
    public ScenarioService(SimulationMapper simulationMapper) {
        this.simulationMapper = simulationMapper;
    }

    /**
     * 读取`list`，供当前业务判断或响应组装使用。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @return 返回场景规则记录结果列表；空集合表示查询成功但无匹配记录。
     */
    public List<ScenarioRuleRecord> list() {
        return simulationMapper.findScenarioRules();
    }

    /**
     * 生成`create`所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；把新建记录写入数据库并保留业务关联。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param rule 需要新增或更新的场景规则。
     *
     * @return 返回读取、创建或更新后的 `ScenarioRuleRecord` 记录。
     */
    @Transactional
    public ScenarioRuleRecord create(ScenarioRuleRecord rule) {
        if (rule.getRuleName() == null || rule.getRuleName().trim().isEmpty()) {
            throw new BusinessValidationException("SCENARIO_NAME_REQUIRED", "场景名称不能为空");
        }
        if (!isSupported(rule.getAction())) {
            throw new BusinessValidationException("SCENARIO_ACTION_INVALID", "场景动作无效");
        }
        if (rule.getDelaySeconds() != null && rule.getDelaySeconds() < 0) {
            throw new BusinessValidationException("SCENARIO_DELAY_INVALID", "延迟秒数不能为负数");
        }
        if (rule.getAmountMin() != null
            && rule.getAmountMax() != null
            && rule.getAmountMin().compareTo(rule.getAmountMax()) > 0) {
            throw new BusinessValidationException("SCENARIO_AMOUNT_INVALID", "金额下限不能大于上限");
        }
        rule.setPriority(rule.getPriority() == null ? 100 : rule.getPriority());
        rule.setDelaySeconds(rule.getDelaySeconds() == null ? 0 : rule.getDelaySeconds());
        rule.setEnabled(rule.getEnabled() == null ? 1 : rule.getEnabled());
        simulationMapper.insertScenarioRule(rule);
        return rule;
    }

    /**
     * 按管理端开关启用或停用场景规则，并保留更新后的规则状态。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param id 业务记录数据库主键。
     * @param enabled 场景规则是否启用。
     */
    public void setEnabled(Long id, boolean enabled) {
        simulationMapper.updateScenarioRuleEnabled(id, enabled ? 1 : 0);
    }

    /**
     * 判断`isSupported`条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param action action字符串值，具体格式由对应协议字段约束。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    private boolean isSupported(String action) {
        return "AUTO_ACCEPT".equals(action)
            || "AUTO_REJECT".equals(action)
            || "CLEARING_FAIL".equals(action)
            || "CLEARING_QUEUE".equals(action)
            || "MANUAL".equals(action)
            || "NO_RESPONSE".equals(action);
    }
}
