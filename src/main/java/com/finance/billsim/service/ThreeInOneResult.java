package com.finance.billsim.service;

import java.util.List;
import lombok.Value;

/**
 * 三合一出票的链式结果。
 *
 * <p><b>职责契约：</b>展示边界：汇总出票、提示承兑、提示收票三阶段结果，
 * 不保存独立状态。
 * <p><b>结构说明：</b>{@code status} 为整体状态；{@code stages} 固定按
 * 出票、提示承兑、提示收票排列。
 * <p><b>关键不变量：</b>后续阶段只有在前一阶段达到可发起状态后才会执行。
 */
@Value
public class ThreeInOneResult {
    String status;
    String packageNo;
    String message;
    List<ThreeInOneStage> stages;
}
