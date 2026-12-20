package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.ScenarioRuleRecord;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 按业务报文维护默认同意或默认拒绝策略。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `RULE_PREFIX`、`POLICY_PRIORITY`、`CATALOG`、`simulationMapper`、`properties`、`view`、`catalog`；主要入口包括 `ResponsePolicyService`、`list`、`setAutoAccept`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class ResponsePolicyService {
    public static final String GLOBAL_RULE_NAME = "DEFAULT_RESPONSE_GLOBAL";
    private static final String RULE_PREFIX = "DEFAULT_RESPONSE_";
    private static final String GLOBAL_BUSINESS_TYPE = "GLOBAL";
    private static final int POLICY_PRIORITY = -1000000;
    private static final Map<String, String[]> CATALOG = catalog();

    private final SimulationMapper simulationMapper;
    private final SimulatorProperties properties;
    private final TransactionTemplate transactionTemplate;
    private final ConcurrentHashMap<String, Object> ruleLocks =
        new ConcurrentHashMap<String, Object>();

    /**
     * 构造 `ResponsePolicyService` 并保存运行期协作者（供单元测试直接构造）。
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param simulationMapper simulation持久化接口，用于读取或写入相关表。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“ResponsePolicyService”处理的输入。
     */
    public ResponsePolicyService(
        SimulationMapper simulationMapper,
        SimulatorProperties properties
    ) {
        this(simulationMapper, properties, null);
    }

    /**
     * 构造 `ResponsePolicyService` 并装配事务模板，使按规则名加锁严格包裹在事务边界之外。
     *
     * <p>实现要点：避免 `@Transactional + synchronized` 的锁提前释放问题，并在多实例首次插入冲突时
     * 在独立新事务中回退为更新，兼容 PostgreSQL 事务中止语义。
     *
     * @param simulationMapper simulation持久化接口。
     * @param properties 仿真配置。
     * @param transactionManager Spring 事务管理器；单测可为 null。
     */
    @Autowired
    public ResponsePolicyService(
        SimulationMapper simulationMapper,
        SimulatorProperties properties,
        PlatformTransactionManager transactionManager
    ) {
        this.simulationMapper = simulationMapper;
        this.properties = properties;
        this.transactionTemplate = transactionManager == null
            ? null
            : new TransactionTemplate(transactionManager);
    }

    /**
     * 读取`list`，供当前业务判断或响应组装使用。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回应答policyview结果列表；空集合表示查询成功但无匹配记录。
     */
    public List<ResponsePolicyView> list() {
        List<ScenarioRuleRecord> allRules = simulationMapper.findScenarioRules();
        Map<String, ScenarioRuleRecord> latestByName = new LinkedHashMap<String, ScenarioRuleRecord>();
        if (allRules != null) {
            for (ScenarioRuleRecord rule : allRules) {
                if (rule == null || rule.getRuleName() == null) {
                    continue;
                }
                ScenarioRuleRecord existing = latestByName.get(rule.getRuleName());
                if (existing == null
                    || (rule.getId() != null && (existing.getId() == null || rule.getId() > existing.getId()))) {
                    latestByName.put(rule.getRuleName(), rule);
                }
            }
        }
        List<ResponsePolicyView> result = new ArrayList<ResponsePolicyView>();
        for (Map.Entry<String, String[]> entry : CATALOG.entrySet()) {
            ScenarioRuleRecord rule = latestByName.get(RULE_PREFIX + entry.getKey());
            result.add(toView(entry.getKey(), entry.getValue(), rule));
        }
        return result;
    }

    /**
     * 按业务不变量处理`setAutoAccept`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param businessType 票据业务类型或报文业务类别。
     * @param autoAccept 是否自动accept的开关。
     *
     * @return 返回 `ResponsePolicyView` 类型的处理结果。
     */
    public ResponsePolicyView setAutoAccept(String businessType, boolean autoAccept) {
        String[] definition = CATALOG.get(businessType);
        if (definition == null) {
            throw new BusinessValidationException(
                "RESPONSE_POLICY_TYPE_UNKNOWN",
                "不支持的自动应答业务类型：" + businessType
            );
        }
        String ruleName = RULE_PREFIX + businessType;
        String action = autoAccept ? "AUTO_ACCEPT" : "AUTO_REJECT";
        upsertPolicyRule(ruleName, businessType, action);
        return view(businessType, definition);
    }

    /**
     * 读取自动应答总开关；未配置时默认开启，保持现有全自动行为。
     *
     * <p>实现要点：全局开关复用场景规则表，规则名固定为 DEFAULT_RESPONSE_GLOBAL；
     * 规则缺失视为自动应答开启，动作不是 AUTO_ACCEPT 或规则未启用视为关闭。
     *
     * @return 返回自动应答总开关视图。
     */
    public GlobalResponsePolicyView global() {
        ScenarioRuleRecord rule = simulationMapper.findScenarioRuleByName(GLOBAL_RULE_NAME);
        boolean autoRespond = rule == null
            || ("AUTO_ACCEPT".equals(rule.getAction())
                && Integer.valueOf(1).equals(rule.getEnabled()));
        return new GlobalResponsePolicyView(autoRespond);
    }

    /**
     * 切换自动应答总开关并持久化。
     *
     * <p>实现要点：首次切换时插入全局场景规则，之后只更新动作；AUTO_ACCEPT 表示开启，
     * MANUAL 表示关闭。关闭后需要对方签收的业务不再自动应答，统一进入人工待办。
     *
     * @param autoRespond 是否自动应答。
     *
     * @return 返回切换后的自动应答总开关视图。
     */
    public GlobalResponsePolicyView setAutoRespond(boolean autoRespond) {
        String action = autoRespond ? "AUTO_ACCEPT" : "MANUAL";
        upsertPolicyRule(GLOBAL_RULE_NAME, GLOBAL_BUSINESS_TYPE, action);
        return new GlobalResponsePolicyView(autoRespond);
    }

    /**
     * 按规则名串行化执行存在则更新、缺失则插入，并在并发唯一键冲突时回退到新事务更新。
     *
     * @param ruleName 策略规则唯一名称。
     * @param businessType 业务类型。
     * @param action 目标策略动作。
     */
    private void upsertPolicyRule(String ruleName, String businessType, String action) {
        Object lock = ruleLocks.computeIfAbsent(ruleName, key -> new Object());
        synchronized (lock) {
            try {
                runInTransaction(() -> {
                    ScenarioRuleRecord existing =
                        simulationMapper.findScenarioRuleByName(ruleName);
                    if (existing == null) {
                        ScenarioRuleRecord rule = new ScenarioRuleRecord();
                        rule.setRuleName(ruleName);
                        rule.setPriority(POLICY_PRIORITY);
                        rule.setBusinessType(businessType);
                        rule.setAction(action);
                        rule.setDelaySeconds(0);
                        rule.setEnabled(1);
                        simulationMapper.insertScenarioRule(rule);
                    } else {
                        simulationMapper.updateScenarioRulePolicy(
                            ruleName,
                            action,
                            POLICY_PRIORITY
                        );
                    }
                });
            } catch (DuplicateKeyException conflict) {
                runInTransaction(() -> simulationMapper.updateScenarioRulePolicy(
                    ruleName,
                    action,
                    POLICY_PRIORITY
                ));
            }
        }
    }

    /**
     * 在事务模板可用时以事务方式执行回调，单测无事务管理器时直接执行。
     *
     * @param action 数据库写操作。
     */
    private void runInTransaction(Runnable action) {
        if (transactionTemplate == null) {
            action.run();
            return;
        }
        transactionTemplate.executeWithoutResult(status -> action.run());
    }

    /**
     * 按业务不变量处理`view`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param businessType 票据业务类型或报文业务类别。
     * @param definition definition对象，类型为 `String[]`，作为“view”处理的输入。
     *
     * @return 返回 `ResponsePolicyView` 类型的处理结果。
     */
    private ResponsePolicyView view(String businessType, String[] definition) {
        ScenarioRuleRecord rule = simulationMapper.findScenarioRuleByName(
            RULE_PREFIX + businessType
        );
        return toView(businessType, definition, rule);
    }

    private ResponsePolicyView toView(
        String businessType,
        String[] definition,
        ScenarioRuleRecord rule
    ) {
        boolean autoAccept = rule == null
            ? properties.isDefaultResponseAutoAccept()
            : "AUTO_ACCEPT".equals(rule.getAction())
                && Integer.valueOf(1).equals(rule.getEnabled());
        return new ResponsePolicyView(
            businessType,
            definition[0],
            definition[1],
            autoAccept,
            rule != null
        );
    }

    /**
     * 按业务不变量处理`catalog`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回 `Map<String, String[]>` 类型的处理结果。
     */
    private static Map<String, String[]> catalog() {
        Map<String, String[]> catalog = new LinkedHashMap<String, String[]>();
        catalog.put("COLLECTION", new String[] {"提示收票", "NES.003.001"});
        catalog.put("ACCEPTANCE", new String[] {"提示承兑", "NES.002.001"});
        catalog.put("GUARANTEE", new String[] {"票据保证", "NES.004.001"});
        catalog.put("PLEDGE", new String[] {"质押申请", "NES.009.001"});
        catalog.put("PLEDGE_RELEASE", new String[] {"质押解除", "NES.010.001"});
        catalog.put("ENDORSEMENT", new String[] {"背书转让", "NES.006.001"});
        catalog.put("DISCOUNT", new String[] {"贴现", "NES.007.001"});
        catalog.put(
            "DISCOUNT_REDEMPTION",
            new String[] {"回购式贴现赎回", "NES.008.001"}
        );
        catalog.put("TRADE_QUOTE", new String[] {"转贴现对话报价", "CES.001.002"});
        catalog.put("TRADE_REPO_PLEDGE", new String[] {"质押式回购对话报价", "CES.004.002"});
        catalog.put("TRADE_REPO_BUYOUT", new String[] {"买断式回购对话报价", "CES.007.002"});
        catalog.put("TRADE_CLICK", new String[] {"转贴现点击成交", "CES.028.002"});
        catalog.put(
            "TRADE_ANONYMOUS",
            new String[] {"质押式回购匿名点击", "CES.033.002"}
        );
        catalog.put("REDISCOUNT_PLEDGE", new String[] {"再贴现质押式回购", "CES.020.002"});
        catalog.put("REDISCOUNT_BUYOUT", new String[] {"再贴现买断", "CES.022.002"});
        catalog.put("PROMPT_PAYMENT", new String[] {"提示付款", "NES.011.001"});
        catalog.put(
            "RECOURSE_SETTLEMENT",
            new String[] {"追索同意清偿", "NES.013.001"}
        );
        return catalog;
    }
}
