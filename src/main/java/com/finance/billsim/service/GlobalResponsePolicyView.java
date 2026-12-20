package com.finance.billsim.service;

import lombok.Value;

/**
 * 自动应答总开关的管理端视图。
 *
 * <p><b>职责契约：</b>只作为管理端返回对象，描述当前是否自动应答；不承载持久化字段，也不执行任何业务判断。
 * <p><b>结构说明：</b>唯一状态为 autoRespond；关闭后需要对方签收的业务进入人工待办。
 * <p><b>关键不变量：</b>字段只读，返回值与场景规则表当前状态保持一致。
 */
@Value
public class GlobalResponsePolicyView {
    boolean autoRespond;
}
