package com.finance.billsim.service;

/**
 * 构造样例报文中的企业、直接参与者和账户 XML 片段。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 无持久字段；主要入口包括 `enterprise`、`direct`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
public final class SampleParticipantXml {
    /**
     * 创建 `SampleParticipantXml` 实例；当前构造器没有运行期依赖，需结合类职责使用。
     *
     * <p>实现要点：执行无依赖的对象初始化；方法体为空时不产生状态、数据库或网络副作用。
     */
    private SampleParticipantXml() {
    }

    /**
     * 生成 `enterprise` 参与者 XML 片段，分别输出企业主体或直接参与者主体。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param identifier 企业或参与主体的唯一识别代码。
     *
     * @return 返回规范化后的字符串结果。
     */
    public static String enterprise(String channelCode, String identifier) {
        return "<AppBrId>" + channelCode + "</AppBrId>"
            + "<NoDrtPtcptInf>"
            + "<Name>" + identifier + "</Name>"
            + "<SocCode>" + identifier + "</SocCode>"
            + "<DistTp>DT01</DistTp>"
            + "<CdAcctInf><Acct>" + identifier + "</Acct></CdAcctInf>"
            + "</NoDrtPtcptInf>";
    }

    /**
     * 生成 `direct` 参与者 XML 片段，分别输出企业主体或直接参与者主体。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    public static String direct(String channelCode, String participantCode) {
        return "<AppBrId>" + channelCode + "</AppBrId>"
            + "<DrtPtcptInf><PtcptId>" + participantCode
            + "</PtcptId></DrtPtcptInf>";
    }
}
