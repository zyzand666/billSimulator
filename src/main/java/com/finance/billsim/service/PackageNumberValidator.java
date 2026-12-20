package com.finance.billsim.service;

import org.springframework.stereotype.Component;

/**
 * 30 位票据包号及 5/6 票种前缀校验。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 无持久字段；主要入口包括 `validate`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Component
public class PackageNumberValidator {

    /**
     * 校验`validate`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param billType 票据类型代码。
     */
    public void validate(String packageNo, String billType) {
        if (packageNo == null || !packageNo.matches("\\d{30}")) {
            throw new BusinessValidationException(
                "PACKAGE_NO_INVALID",
                "CPES 票据包号必须为 30 位数字"
            );
        }
        char prefix = packageNo.charAt(0);
        if (prefix != '5' && prefix != '6') {
            throw new BusinessValidationException(
                "PACKAGE_NO_PREFIX_INVALID",
                "票据包号必须以 5（银票/财票）或 6（商票）开头"
            );
        }
        if ("AC01".equals(billType) && prefix != '5') {
            throw new BusinessValidationException(
                "PACKAGE_NO_TYPE_MISMATCH",
                "银票/财票票据包号必须以 5 开头"
            );
        }
        if ("AC02".equals(billType) && prefix != '6') {
            throw new BusinessValidationException(
                "PACKAGE_NO_TYPE_MISMATCH",
                "商票票据包号必须以 6 开头"
            );
        }
    }
}
