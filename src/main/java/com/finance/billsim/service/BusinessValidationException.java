package com.finance.billsim.service;

/**
 * 可返回业务错误码的领域校验异常。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `code`；主要入口包括 `BusinessValidationException`、`getCode`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
public class BusinessValidationException extends RuntimeException {
    private final String code;

    /**
     * 构造 `BusinessValidationException` 并保存运行期协作者。注入内容包括：业务或协议结果代码、待处理或解析的报文对象
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param code 业务或协议结果代码。
     * @param message 待处理或解析的报文对象。
     */
    public BusinessValidationException(String code, String message) {
        super(message);
        this.code = code;
    }

    /**
     * 返回异常携带的稳定错误码，调用方不得依赖易变的错误说明文本。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String getCode() {
        return code;
    }
}
