package com.finance.billsim.service;

import java.util.List;
import lombok.Value;

/**
 * 业务发起接收方候选。
 *
 * <p><b>职责契约：</b>展示边界：本类返回 {@code FIXED}、{@code SELECT}、{@code ISSUE}
 * 或 {@code EXCHANGE} 模式及候选账户；页面根据模式决定只读展示或下拉选择。
 * <p><b>结构说明：</b>{@code ISSUE} 模式返回空候选，由出票表单分别选择承兑人和收款人；
 * {@code EXCHANGE} 模式也返回空候选，页面固定展示票交所仿真端。
 * <p><b>关键不变量：</b>固定接收方必须来自票据或质押记录，不能由页面改写。
 */
@Value
public class BusinessInitiationReceiver {
    String mode;
    List<BusinessInitiationAccount> options;
}
