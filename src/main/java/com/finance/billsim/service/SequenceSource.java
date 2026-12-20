package com.finance.billsim.service;

/**
 * 业务编号序列来源。
 *
 * <p><b>职责契约：</b>业务边界：本接口只提供单调递增的序列值，不承诺跨进程连续，也不承载票据业务状态。
 * <p><b>结构说明：</b>唯一入口为 `next`；生产实现使用独立连接按块分配，测试实现可以使用内存计数器。
 * <p><b>关键不变量：</b>同一个序列名返回的值必须唯一且单调递增；进程重启或事务回滚允许产生编号空洞。
 */
public interface SequenceSource {
    /**
     * 取得指定序列的下一个值。
     *
     * <p>实现要点：调用方只依赖返回值的唯一性，不依赖连续性；序列名必须由应用内部生成，不能来自外部请求。
     *
     * @param sequenceName 序列名称。
     *
     * @return 下一个序列值。
     */
    long next(String sequenceName);

    /**
     * 确保指定序列的当前已持久化水位不低于给定下界，防止历史存量数据与发号序列产生主键冲突。
     *
     * <p>实现要点：默认实现为空操作，供无需数据库校准的内存桩使用；数据库实现应以独立事务推进水位并淘汰低于下界的内存缓存号段。
     *
     * @param sequenceName 序列名称。
     * @param minimumValue 需要保证的最小历史已用主键值。
     */
    default void ensureAtLeast(String sequenceName, long minimumValue) {
    }
}
