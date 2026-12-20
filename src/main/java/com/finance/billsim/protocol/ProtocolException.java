package com.finance.billsim.protocol;

/**
 * 报文头、XML 或 XSD 协议校验失败异常。
 *
 * <p><b>职责契约：</b>协议边界：字段解析和生成必须服从 191 字节传输头、方向 XSD、XML 安全限制和字段基数；本类不得绕过统一入站校验直接调用业务处理器。
 * <p><b>结构说明：</b>协议处理入口/辅助操作包括 `ProtocolException`、`ProtocolException`、`getCode`；格式错误必须转换为统一协议异常。
 * <p><b>关键不变量：</b>长度、摘要、XSD、命名空间和外部实体限制必须先于业务字段使用。
 */
public class ProtocolException extends RuntimeException {
    private final String code;

    /**
     * 构造 `ProtocolException` 并保存运行期协作者。注入内容包括：业务或协议结果代码、待处理或解析的报文对象
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param code 业务或协议结果代码。
     * @param message 待处理或解析的报文对象。
     */
    public ProtocolException(String code, String message) {
        super(message);
        this.code = code;
    }

    /**
     * 构造 `ProtocolException` 并保存运行期协作者。注入内容包括：业务或协议结果代码、待处理或解析的报文对象、cause对象，类型为 `Throwable`，作为“ProtocolException”处理的输入
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param code 业务或协议结果代码。
     * @param message 待处理或解析的报文对象。
     * @param cause cause对象，类型为 `Throwable`，作为“ProtocolException”处理的输入。
     */
    public ProtocolException(String code, String message, Throwable cause) {
        super(message, cause);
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
