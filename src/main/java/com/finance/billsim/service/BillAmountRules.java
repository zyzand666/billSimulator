package com.finance.billsim.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Bill Amount Rules 的 类型。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 无持久字段；主要入口包括 `validateStandardAmount`、`units`、`rangeCount`、`amountForRange`、`fullRange`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
public final class BillAmountRules {
    /** CPES 电票唯一允许的标准金额：人民币一分钱。 */
    public static final BigDecimal STANDARD_AMOUNT = new BigDecimal("0.01");

    /**
     * 创建 `BillAmountRules` 实例；当前构造器没有运行期依赖，需结合类职责使用。
     *
     * <p>实现要点：执行无依赖的对象初始化；方法体为空时不产生状态、数据库或网络副作用。
     */
    private BillAmountRules() {
    }

    /**
     * 校验调用方提供的 StdAmt 是否严格等于人民币一分钱。字段缺省时由报文结构和 XSD 决定，但字段一旦出现，任何非 0.01 元币值都会拒绝。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param standardAmount CPES 电票标准金额，本项目强制为 0.01 元。
     */
    public static void validateStandardAmount(BigDecimal standardAmount) {
        // StdAmt 是 CPES 标准单位，不是票面总额；只要出现就必须精确等于 0.01 元。
        if (standardAmount != null && standardAmount.compareTo(STANDARD_AMOUNT) != 0) {
            throw new BusinessValidationException(
                "STANDARD_AMOUNT_INVALID",
                "CPES 电票标准金额必须固定为 0.01 元"
            );
        }
    }

    /**
     * 把票面金额精确换算成一分钱单位的数量。该数量直接决定子票区间截止序号，因此使用无舍入除法；空金额、非正金额或不足一分的金额都不能进入票据主档。
     *
     * <p>实现要点：按 0.01 元单位精确解析或组装包含端点的子票区间，不进行舍入。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param amount 需要按金融精度处理的金额。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    public static long units(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new BusinessValidationException(
                "AMOUNT_INVALID",
                "票据金额必须大于零"
            );
        }
        try {
            // 区间序号与金额必须一一对应，因此不得进行任何舍入。
            return amount.divide(STANDARD_AMOUNT, 0, RoundingMode.UNNECESSARY)
                .longValueExact();
        } catch (ArithmeticException exception) {
            throw new BusinessValidationException(
                "AMOUNT_NOT_ONE_CENT_MULTIPLE",
                "票据金额必须能精确换算为整数分"
            );
        }
    }

    /**
     * 解析包含起止端点的 12 位子票区间并计算其中包含的一分钱单位数量。起点必须大于零、终点不得小于起点，格式或数字非法时统一拒绝。
     *
     * <p>实现要点：按 0.01 元单位精确解析或组装包含端点的子票区间，不进行舍入；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param subrange 12 位起止序号组成的包含端点子票区间。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    public static long rangeCount(String subrange) {
        // 不可分包票据使用 “0” 表示没有子票区间，不能按普通数字区间解析。
        if (subrange == null || "0".equals(subrange) || subrange.isEmpty()) {
            return 0L;
        }
        String[] parts = subrange.split(",");
        if (parts.length != 2) {
            throw new BusinessValidationException(
                "SUBRANGE_INVALID",
                "子票区间格式应为 12 位起始序号,12 位结束序号"
            );
        }
        try {
            long start = Long.parseLong(parts[0]);
            long end = Long.parseLong(parts[1]);
            // 起点从 1 开始，且端点包含在金额范围内，因此结束序号不得小于起始序号。
            if (start <= 0 || end < start) {
                throw new BusinessValidationException(
                    "SUBRANGE_INVALID",
                    "子票区间范围无效"
                );
            }
            return end - start + 1L;
        } catch (NumberFormatException exception) {
            throw new BusinessValidationException(
                "SUBRANGE_INVALID",
                "子票区间序号必须为数字"
            );
        }
    }

    /**
     * 把子票区间包含的一分钱单位数量还原为 BigDecimal 金额，用于 DVP 部分清偿、区间权属和票据金额一致性校验。
     *
     * <p>实现要点：按 0.01 元单位精确解析或组装包含端点的子票区间，不进行舍入；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param subrange 12 位起止序号组成的包含端点子票区间。
     *
     * @return 返回按金融精度计算的金额。
     */
    public static BigDecimal amountForRange(String subrange) {
        // 起止端点均包含在内，金额按区间内的一分钱单位数量汇总。
        return STANDARD_AMOUNT.multiply(BigDecimal.valueOf(rangeCount(subrange)));
    }

    /**
     * 根据票据的总一分钱单位数生成从 000000000001 开始、包含终点的完整子票区间。补齐到 12 位是 CPES 协议格式要求。
     *
     * <p>实现要点：按 0.01 元单位精确解析或组装包含端点的子票区间，不进行舍入。
     *
     * @param end 子票区间的结束序号。
     *
     * @return 返回规范化后的字符串结果。
     */
    public static String fullRange(long end) {
        // CPES 要求起止序号分别补齐到 12 位，并用逗号连接成包含端点区间。
        return String.format("%012d,%012d", 1L, end);
    }
}
