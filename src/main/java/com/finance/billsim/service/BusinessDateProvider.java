package com.finance.billsim.service;

import java.time.LocalDate;

/**
 * 票交所业务日期读取契约。
 *
 * <p><b>职责契约：</b>业务边界：本接口只暴露“当前票交所业务日期”，不暴露自然日、实际时间或切日能力；
 * 业务服务依赖本接口，测试可注入固定业务日期。
 * <p><b>结构说明：</b>唯一方法 `currentDate` 必须返回数据库中的当前业务日期，而不是 `LocalDate.now()`。
 * <p><b>关键不变量：</b>实现不得在读取时隐式切日；业务日期只能由切日任务推进。
 */
@FunctionalInterface
public interface BusinessDateProvider {
    /**
     * 返回当前票交所业务日期。
     *
     * <p>实现要点：返回值必须来自持久化的业务日期状态，不能直接取服务器自然日。
     *
     * @return 当前业务日期。
     */
    LocalDate currentDate();
}
