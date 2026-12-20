package com.finance.billsim.service;

import lombok.Value;

/**
 * 三合一出票中的单个阶段结果。
 *
 * <p><b>职责契约：</b>展示边界：记录出票、承兑、收票三个阶段的处理状态，
 * 不直接修改票据。
 * <p><b>结构说明：</b>{@code status} 使用统一入站结果状态；未发起的后续阶段
 * 使用 {@code WAITING}。
 * <p><b>关键不变量：</b>阶段顺序固定为出票、提示承兑、提示收票。
 */
@Value
public class ThreeInOneStage {
    String code;
    String name;
    String messageCode;
    String status;
    Long messageInstanceId;
    String resultMessage;
}
