package com.finance.billsim.service;

import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Service;

/**
 * 交易报价、询价和成交编号生成。
 *
 * <p><b>职责契约：</b>业务边界：本类只协调交易编号生成，不参与交易业务状态；编号由独立号段分配器生成。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `DAY`、`sequenceSource`、`clock`、`next`；主要入口包括 `TradeIdService`、`nextQuoteId`、`nextDealId`、`nextInquiryId`、`nextClickQuoteId`、`nextAnonymousQuoteId`。
 * <p><b>关键不变量：</b>同一交易编号不得重复；事务回滚允许产生编号空洞。
 */
@Service
public class TradeIdService {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyMMdd");
    private static final DateTimeFormatter FULL_DAY = DateTimeFormatter.ofPattern("yyyyMMdd");
    private final SequenceSource sequenceSource;
    private final BusinessDateProvider businessDateProvider;

    /**
     * 构造 `TradeIdService` 并保存运行期协作者。注入内容包括：业务编号序列来源和统一业务时钟。
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param sequenceSource 业务编号序列来源。
     * @param businessDateProvider 票交所业务日期提供者。
     */
    public TradeIdService(
        SequenceSource sequenceSource,
        BusinessDateProvider businessDateProvider
    ) {
        this.sequenceSource = sequenceSource;
        this.businessDateProvider = businessDateProvider;
    }

    /**
     * 生成`QuoteId`，由数据库序列递增并拼接业务前缀。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String nextQuoteId() {
        return next("TRADE_QUOTE", "Q");
    }

    /**
     * 生成`DealId`，由数据库序列递增并拼接业务前缀。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String nextDealId() {
        return next("TRADE_DEAL", "D");
    }

    /**
     * 生成`InquiryId`，由数据库序列递增并拼接业务前缀。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String nextInquiryId() {
        return next("TRADE_INQUIRY", "I");
    }

    /**
     * 生成`ClickQuoteId`，由数据库序列递增并拼接业务前缀。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String nextClickQuoteId() {
        return next("TRADE_CLICK_QUOTE", "C");
    }

    /**
     * 生成`AnonymousQuoteId`，由数据库序列递增并拼接业务前缀。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String nextAnonymousQuoteId() {
        return next("TRADE_ANONYMOUS_QUOTE", "A");
    }

    /**
     * 生成 17 位再贴现申请单编号（满足 MaxMin17AlphaNumericText 规范）。
     *
     * <p>实现要点：以 R + 8 位业务日期 + 8 位序列拼接生成 17 位唯一编号。
     *
     * @return 17 位再贴现申请单编号。
     */
    public String nextRediscountApplyId() {
        long value = sequenceSource.next("REDISCOUNT_APPLY");
        String id = "R" + FULL_DAY.format(businessDateProvider.currentDate())
            + String.format("%08d", value);
        if (id.length() != 17) {
            throw new IllegalStateException("再贴现申请单编号长度不是 17 位：" + id);
        }
        return id;
    }

    /**
     * 生成再贴现申请单修改关联号（10 位以内纯数字，用于退回后修改重发与作废关联）。
     *
     * <p>实现要点：从独立序列号段单调递增，确保每次退回下发与原值不同。
     *
     * @return 申请单修改关联号。
     */
    public String nextRediscountRelId() {
        long value = sequenceSource.next("REDISCOUNT_REL_SEQ");
        return String.format("%08d", value);
    }

    /**
     * 生成下一个，由数据库序列递增并拼接业务前缀。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param sequenceName sequence名称字符串值，具体格式由对应协议字段约束。
     * @param prefix prefix字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String next(String sequenceName, String prefix) {
        long value = sequenceSource.next(sequenceName);
        String id = prefix + DAY.format(businessDateProvider.currentDate())
            + String.format("%09d", value);
        if (id.length() != 16) {
            throw new IllegalStateException("交易编号长度不是 16 位：" + id);
        }
        return id;
    }
}
