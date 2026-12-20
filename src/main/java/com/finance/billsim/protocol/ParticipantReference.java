package com.finance.billsim.protocol;

import lombok.Data;

/**
 * 报文中的参与机构、企业主体和账户信息投影。
 *
 * <p><b>职责契约：</b>协议边界：字段解析和生成必须服从 191 字节传输头、方向 XSD、XML 安全限制和字段基数；本类不得绕过统一入站校验直接调用业务处理器。
 * <p><b>结构说明：</b>协议处理入口/辅助操作包括 `hasDirectSubjectIdentifier`；格式错误必须转换为统一协议异常。
 * <p><b>关键不变量：</b>长度、摘要、XSD、命名空间和外部实体限制必须先于业务字段使用。
 */
@Data
public class ParticipantReference {
    /**
     * `ParticipantReference` 的内嵌 `IdentificationType` 枚举取值，用于把相关配置、请求或结果字段组织在所属类型的作用域内。
     *
     * <p><b>职责契约：</b>协议边界：字段解析和生成必须服从 191 字节传输头、方向 XSD、XML 安全限制和字段基数；本类不得绕过统一入站校验直接调用业务处理器。
     * <p><b>结构说明：</b>协议处理入口/辅助操作包括 协议字段；格式错误必须转换为统一协议异常。
     * <p><b>关键不变量：</b>长度、摘要、XSD、命名空间和外部实体限制必须先于业务字段使用。
     */
    public enum IdentificationType {
        DIRECT_SUBJECT_IDENTIFIER,
        SOCIAL_CODE,
        TICKET_ACCOUNT,
        BANK_ACCOUNT
    }

    private String channelCode;
    private IdentificationType identificationType;
    private String identifier;
    private String directParticipantIdentifier;
    private String name;
    private String socialCode;
    private String distributionType;
    private String ticketAccountNo;
    private String bankAccountName;
    private String bankAccountNo;
    private String bankOpenBranchId;

    /**
     * 判断`hasDirectSubjectIdentifier`条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    public boolean hasDirectSubjectIdentifier() {
        return identificationType == IdentificationType.DIRECT_SUBJECT_IDENTIFIER;
    }

}
