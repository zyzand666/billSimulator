package com.finance.billsim.web;

import com.finance.billsim.service.GlobalResponsePolicyView;
import com.finance.billsim.service.IdeEnvironmentEventBus;
import com.finance.billsim.service.ResponsePolicyService;
import com.finance.billsim.service.ResponsePolicyView;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 提供按业务报文切换自动同意或自动拒绝的管理接口。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责请求绑定、管理查询或服务调用，不直接访问数据库，也不替代服务层执行金额、状态和权属校验。
 * <p><b>结构说明：</b>对外 HTTP 动作包括 `ResponsePolicyAdminController`、`list`、`setAutoAccept`；返回对象直接决定管理端可观察的数据结构。
 * <p><b>关键不变量：</b>HTTP 层不得吞掉业务错误码；请求参数和服务返回值必须保持可追踪。
 */
@RestController
@RequestMapping("/api/response-policies")
public class ResponsePolicyAdminController {
    private final ResponsePolicyService responsePolicyService;
    private IdeEnvironmentEventBus ideEventBus;

    /**
     * 注入可选的 IDE 环境变更事件总线，用于广播默认应答策略变更。
     *
     * @param ideEventBus IDE 环境变更事件总线。
     */
    @Autowired(required = false)
    public void setIdeEventBus(IdeEnvironmentEventBus ideEventBus) {
        this.ideEventBus = ideEventBus;
    }

    /**
     * 构造 `ResponsePolicyAdminController` 并保存运行期协作者。注入内容包括：应答policy业务组件，用于完成对应的校验、编排或持久化
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param responsePolicyService 应答policy业务组件，用于完成对应的校验、编排或持久化。
     */
    public ResponsePolicyAdminController(
        ResponsePolicyService responsePolicyService
    ) {
        this.responsePolicyService = responsePolicyService;
    }

    /**
     * 处理 `list` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回应答policyview结果列表；空集合表示查询成功但无匹配记录。
     */
    @GetMapping
    public List<ResponsePolicyView> list() {
        return responsePolicyService.list();
    }

    /**
     * 查询自动应答总开关当前状态。
     *
     * <p>实现要点：直接返回服务层视图；规则未配置时按默认开启处理。
     *
     * @return 返回自动应答总开关视图。
     */
    @GetMapping("/global")
    public GlobalResponsePolicyView getGlobal() {
        return responsePolicyService.global();
    }

    /**
     * 切换自动应答总开关。
     *
     * <p>实现要点：关闭后需要对方签收的业务不再自动处理，进入人工应答待办。
     *
     * @param autoRespond 是否自动应答。
     *
     * @return 返回切换后的自动应答总开关视图。
     */
    @PostMapping("/global")
    public GlobalResponsePolicyView setGlobal(
        @RequestParam("autoRespond") boolean autoRespond
    ) {
        GlobalResponsePolicyView result = responsePolicyService.setAutoRespond(autoRespond);
        if (ideEventBus != null) {
            ideEventBus.publishGlobal(
                "RESPONSE_POLICY_CHANGED",
                "WARN",
                "全局自动应答总开关已变更",
                "自动应答总开关已切换为：" + (autoRespond ? "开启自动应答" : "关闭（全部转人工待办）")
            );
        }
        return result;
    }

    /**
     * 处理 `setAutoAccept` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param businessType 票据业务类型或报文业务类别。
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回 `ResponsePolicyView` 类型的处理结果。
     */
    @PostMapping("/{businessType}/auto-accept")
    public ResponsePolicyView setAutoAccept(
        @PathVariable("businessType") String businessType,
        @RequestParam boolean value
    ) {
        ResponsePolicyView result = responsePolicyService.setAutoAccept(businessType, value);
        if (ideEventBus != null) {
            ideEventBus.publishGlobal(
                "RESPONSE_POLICY_CHANGED",
                "WARN",
                "业务默认应答策略已变更：" + businessType,
                "业务类型 " + businessType + " 已改为默认【" + (value ? "自动同意签收" : "自动拒绝签收") + "】"
            );
        }
        return result;
    }
}
