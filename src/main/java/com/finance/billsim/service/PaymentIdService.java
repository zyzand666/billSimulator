package com.finance.billsim.service;

import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 清算请求和交割单编号生成。
 *
 * <p><b>职责契约：</b>业务边界：本类只协调清算编号生成，不参与清算业务状态；编号由独立号段分配器生成。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `DATE`、`sequenceSource`、`clock`；主要入口包括 `PaymentIdService`、`nextClearingOrderNo`。
 * <p><b>关键不变量：</b>同一清算编号不得重复；事务回滚允许产生编号空洞。
 */
@Service
public class PaymentIdService {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private final SequenceSource sequenceSource;
    private final BusinessDateProvider businessDateProvider;

    /**
     * 构造 `PaymentIdService` 并保存运行期协作者。注入内容包括：业务编号序列来源和统一业务时钟。
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param sequenceSource 业务编号序列来源。
     * @param businessDateProvider 票交所业务日期提供者。
     */
    public PaymentIdService(
        SequenceSource sequenceSource,
        BusinessDateProvider businessDateProvider
    ) {
        this.sequenceSource = sequenceSource;
        this.businessDateProvider = businessDateProvider;
    }

    /**
     * 生成`ClearingOrderNo`，由数据库序列递增并补齐清算业务前缀。
     *
     * <p>实现要点：序列值来自独立号段分配器，不占用清算业务事务的序列行锁。
     *
     * @return 返回规范化后的字符串结果。
     */
    @Transactional
    public String nextClearingOrderNo() {
        long value = sequenceSource.next("CLEARING_REQUEST");
        String sequence = String.format("%013d", value);
        return "DLV" + DATE.format(businessDateProvider.currentDate()) + sequence;
    }
}
