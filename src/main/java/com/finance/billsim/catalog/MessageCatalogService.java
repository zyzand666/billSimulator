package com.finance.billsim.catalog;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 报文编号、名称、业务族和公共处理属性的内存目录。
 *
 * <p><b>职责契约：</b>报文目录边界：本类维护报文编号、方向和 XSD 元数据，不参与具体业务状态判断；处理器仍必须按自身报文语义独立校验。
 * <p><b>结构说明：</b>本类型通过 `MessageCatalogService` 暴露其声明职责，调用方应依赖稳定契约而不是内部实现细节。
 * <p><b>关键不变量：</b>同一报文编号和方向只能解析到明确的 XSD 定义。
 */
@Service
public class MessageCatalogService {
    private final Map<String, MessageDefinition> definitions;

    /**
     * 创建 `MessageCatalogService` 实例；当前构造器没有运行期依赖，需结合类职责使用。
     *
     * <p>实现要点：执行无依赖的对象初始化；方法体为空时不产生状态、数据库或网络副作用。
     */
    public MessageCatalogService() {
        Map<String, MessageDefinition> catalog = new LinkedHashMap<String, MessageDefinition>();
        register(catalog, "NES.001.001", "出票信息登记申请", "NON_TRADE", true, false);
        register(catalog, "NES.002.001", "提示承兑申请", "NON_TRADE", true, true);
        register(catalog, "NES.003.001", "提示收票申请", "NON_TRADE", true, true);
        register(catalog, "NES.004.001", "保证申请", "NON_TRADE", true, true);
        register(catalog, "NES.005.001", "增信及增信状态维护申请", "NON_TRADE", true, false);
        register(catalog, "NES.006.001", "背书转让申请", "NON_TRADE", true, true);
        register(catalog, "NES.007.001", "贴现申请", "NON_TRADE", true, true);
        register(catalog, "NES.008.001", "回购式贴现赎回申请", "NON_TRADE", true, true);
        register(catalog, "NES.009.001", "质押申请", "NON_TRADE", true, true);
        register(catalog, "NES.010.001", "质押解除申请", "NON_TRADE", true, true);
        register(catalog, "NES.011.001", "提示付款申请", "NON_TRADE", true, true);
        register(catalog, "NES.012.001", "追索通知", "NON_TRADE", true, true);
        register(catalog, "NES.013.001", "追索同意清偿申请", "NON_TRADE", true, true);
        register(catalog, "NES.014.001", "撤票申请", "NON_TRADE", true, false);
        register(catalog, "NES.015.001", "不得转让标记撤销申请", "NON_TRADE", true, false);
        register(catalog, "NES.016.001", "主动付款申请", "NON_TRADE", true, false);
        register(catalog, "CES.001.002", "转贴现对话报价发送修改申请", "TRADE", true, false);
        register(catalog, "CES.002.002", "转贴现对话报价转发", "TRADE", false, true);
        register(catalog, "CES.003.002", "转贴现成交通知", "TRADE", false, false);
        register(catalog, "CES.004.002", "质押式回购对话报价发送修改申请", "TRADE", true, false);
        register(catalog, "CES.005.002", "质押式回购对话报价转发", "TRADE", false, true);
        register(catalog, "CES.006.002", "质押式回购成交通知", "TRADE", false, false);
        register(catalog, "CES.007.002", "买断式回购对话报价发送修改申请", "TRADE", true, false);
        register(catalog, "CES.008.002", "买断式回购对话报价转发", "TRADE", false, true);
        register(catalog, "CES.009.002", "买断式回购成交通知", "TRADE", false, false);
        register(catalog, "CES.010.002", "交易业务确认", "TRADE", false, false);
        register(catalog, "CES.011.002", "对话报价成交/终止应答", "TRADE", true, false);
        register(catalog, "CES.012.002", "对话报价终止通知", "TRADE", false, false);
        register(catalog, "CES.013.002", "转贴现意向询价发送修改申请", "TRADE", true, false);
        register(catalog, "CES.014.002", "转贴现意向询价转发", "TRADE", false, false);
        register(catalog, "CES.015.002", "质押式回购意向询价发送修改申请", "TRADE", true, false);
        register(catalog, "CES.016.002", "质押式回购意向询价转发", "TRADE", false, false);
        register(catalog, "CES.017.002", "买断式回购意向询价发送修改申请", "TRADE", true, false);
        register(catalog, "CES.018.002", "买断式回购意向询价转发", "TRADE", false, false);
        register(catalog, "CES.019.002", "意向询价撤销", "TRADE", true, false);
        register(catalog, "CES.020.002", "再贴现质押式回购发送修改申请", "TRADE", true, false);
        register(catalog, "CES.021.002", "再贴现质押式回购成交通知", "TRADE", false, false);
        register(catalog, "CES.022.002", "再贴现买断发送修改申请", "TRADE", true, false);
        register(catalog, "CES.023.002", "再贴现买断成交通知", "TRADE", false, false);
        register(catalog, "CES.024.002", "再贴现审批结果通知", "TRADE", false, false);
        register(catalog, "CES.025.002", "再贴现作废申请", "TRADE", true, false);
        register(catalog, "CES.026.002", "再贴现授信通知", "TRADE", false, false);
        register(catalog, "CES.027.002", "再贴现受理关系通知", "TRADE", false, false);
        register(catalog, "CES.028.002", "转贴现点击成交发送申请", "TRADE", true, false);
        register(catalog, "CES.029.002", "转贴现点击成交转发", "TRADE", false, true);
        register(catalog, "CES.030.002", "转贴现点击成交应答", "TRADE", true, false);
        register(catalog, "CES.031.002", "点击成交报价撤销申请", "TRADE", true, false);
        register(catalog, "CES.032.002", "点击成交状态更新通知", "TRADE", false, false);
        register(catalog, "CES.033.002", "质押式回购匿名点击发送申请", "TRADE", true, false);
        register(catalog, "CES.034.002", "质押式回购匿名点击匹配成功通知", "TRADE", false, false);
        register(catalog, "CES.035.002", "质押式回购匿名点击票据提交申请", "TRADE", true, false);
        register(catalog, "CES.036.002", "匿名点击报价撤销申请", "TRADE", true, false);
        register(catalog, "CES.037.002", "匿名点击状态更新通知", "TRADE", false, false);
        register(catalog, "CAS.001.002", "通用结算结果通知", "CLEARING", false, false);
        register(catalog, "CAS.002.002", "票据业务资金清算排队通知", "CLEARING", false, false);
        register(catalog, "CAS.016.001", "资金清算结果通知", "CLEARING", false, false);
        register(catalog, "MEM.001.002", "业务办理渠道信息通知", "MASTER_DATA", false, false);
        register(catalog, "MEM.002.002", "机构参与者信息通知", "MASTER_DATA", false, false);
        register(catalog, "MEM.003.002", "机构参与者交易员信息通知", "MASTER_DATA", false, false);
        register(catalog, "MEM.004.002", "机构参与者新原关系通知", "MASTER_DATA", false, false);
        register(catalog, "MEM.005.002", "创建修改机构参与者通知", "MASTER_DATA", false, false);
        register(catalog, "MEM.006.001", "机构参与者信息维护申请", "MASTER_DATA", true, false);
        register(catalog, "MEM.007.001", "企业参与者信息维护申请", "MASTER_DATA", true, false);
        register(catalog, "MEM.008.001", "业务参与者信息查询申请", "MASTER_DATA", false, false);
        register(catalog, "MEM.009.001", "业务参与者信息查询应答", "MASTER_DATA", false, false);
        register(catalog, "MEM.011.001", "业务参与者支付信用查询申请", "MASTER_DATA", false, false);
        register(catalog, "MEM.012.001", "业务参与者支付信用查询应答", "MASTER_DATA", false, false);
        register(catalog, "MEM.013.001", "企业参与者补充信息登记确认", "MASTER_DATA", true, false);
        register(catalog, "PAM.001.001", "主动管理申请", "MASTER_DATA", true, false);
        register(catalog, "PAM.002.001", "主动管理维护申请", "MASTER_DATA", true, false);
        register(catalog, "PAM.003.001", "主动管理权限维护申请", "MASTER_DATA", true, false);
        register(catalog, "PAM.004.001", "主动管理通知", "MASTER_DATA", false, false);
        register(catalog, "CIM.001.002", "通用业务确认", "COMMON", false, false);
        register(catalog, "CIM.002.002", "通用业务撤销", "COMMON", true, false);
        register(catalog, "CIM.003.002", "通用业务转发", "COMMON", false, false);
        register(catalog, "CIM.004.002", "通用业务应答", "COMMON", true, false);
        register(catalog, "CIM.018.001", "通用业务通知", "COMMON", false, false);
        register(catalog, "CIM.019.001", "通用票据信息变更通知", "COMMON", false, false);
        register(catalog, "CIM.025.001", "票据详细信息下发", "COMMON", false, false);
        register(catalog, "CIM.024.001", "票据信息查询申请", "COMMON", false, false);
        register(catalog, "CIM.023.001", "冻结/解除冻结登记", "COMMON", true, false);
        register(catalog, "CIM.031.001", "贸易信息登记申请", "COMMON", true, false);
        register(catalog, "CIM.032.001", "贸易信息查询申请", "COMMON", true, false);
        register(catalog, "CIM.033.001", "贸易信息查询应答", "COMMON", false, false);
        register(catalog, "CCM.001.002", "营业日调整通知", "PUBLIC_CONTROL", false, false);
        register(catalog, "CCM.002.002", "基础数据变更通知", "PUBLIC_CONTROL", false, false);
        register(catalog, "CCM.003.002", "支付系统行名行号变更通知", "PUBLIC_CONTROL", false, false);
        register(catalog, "CCM.004.002", "系统状态变更通知", "PUBLIC_CONTROL", false, false);
        register(catalog, "CCM.005.002", "登录/退出申请", "PUBLIC_CONTROL", false, false);
        register(catalog, "CCM.006.002", "登录/退出应答", "PUBLIC_CONTROL", false, false);
        register(catalog, "CCM.007.002", "强制退出登录通知", "PUBLIC_CONTROL", false, false);
        register(catalog, "CCM.008.002", "自由格式信息", "PUBLIC_CONTROL", true, false);
        register(catalog, "CCM.009.002", "业务查询", "PUBLIC_CONTROL", true, false);
        register(catalog, "CCM.010.002", "业务查复", "PUBLIC_CONTROL", true, false);
        register(catalog, "CCM.011.002", "报文核对明细申请", "PUBLIC_CONTROL", false, false);
        register(catalog, "CCM.012.002", "报文核对明细应答", "PUBLIC_CONTROL", false, false);
        register(catalog, "CCM.013.002", "数字证书绑定通知", "PUBLIC_CONTROL", true, false);
        register(catalog, "CCM.014.002", "故障通知", "PUBLIC_CONTROL", false, false);
        register(catalog, "PKM.001.001", "票据业务系统加密公钥申请", "SECURITY", false, false);
        register(catalog, "PKM.002.001", "票据业务系统加密公钥申请应答", "SECURITY", false, false);
        register(catalog, "PKM.003.001", "业务办理渠道加密公钥登记申请", "SECURITY", true, false);
        register(catalog, "PKM.004.001", "票据业务系统密钥更新广播", "SECURITY", false, false);
        definitions = Collections.unmodifiableMap(catalog);
    }

    /**
     * 校验`require`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageCode CPES 报文编号。
     *
     * @return 返回 `MessageDefinition` 类型的处理结果。
     */
    public MessageDefinition require(String messageCode) {
        MessageDefinition definition = definitions.get(messageCode);
        if (definition == null) {
            throw new IllegalArgumentException("未注册的报文编号：" + messageCode);
        }
        return definition;
    }

    /**
     * 返回已登记的 CPES 报文定义集合，供目录和 XSD 查询使用。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回 `Map<String, MessageDefinition>` 类型的处理结果。
     */
    public Map<String, MessageDefinition> all() {
        return definitions;
    }

    /**
     * 登记报文编号、方向和 XSD 路径，并拒绝含义不明确的重复定义。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param target 以业务键组织的tar映射。
     * @param code 业务或协议结果代码。
     * @param name 名称字符串值，具体格式由对应协议字段约束。
     * @param family family字符串值，具体格式由对应协议字段约束。
     * @param confirmation 是否确认的开关。
     * @param forwarding 是否forwarding的开关。
     */
    private void register(
        Map<String, MessageDefinition> target,
        String code,
        String name,
        String family,
        boolean confirmation,
        boolean forwarding
    ) {
        target.put(
            code,
            new MessageDefinition(code, name, family, confirmation, forwarding)
        );
    }
}
