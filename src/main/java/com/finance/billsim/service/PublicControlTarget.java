package com.finance.billsim.service;

import java.util.List;
import lombok.Data;

/**
 * 公共控制弹窗可选的目标渠道。
 *
 * <p><b>职责契约：</b>接口边界：本类只汇总渠道代码、机构参与者代码、名称、类别、状态、运行状态、会话状态和内部模拟标记，
 * 供页面下拉、CCM007 登录态提示、CCM014 广播目标、CCM013 证书上送目标和路由提示使用，不参与报文生成或业务校验。
 * <p><b>结构说明：</b>{@code internal} 直接来自运行配置的内部虚拟目标判断，
 * 与 {@code OutboxService} 的实际路由保持一致；{@code memSysStatus} 来自 CCM014 运行状态注册表，
 * 未登记的渠道为空，页面按“未登记/正常”展示；{@code sessionStatus} 反映渠道当前是否处于 {@code LOGGED_IN}；
 * {@code participantCode} 用于报文标识号生成，平台渠道或未登记机构参与者时为空；{@code participants} 汇总该渠道下
 * 全部有效的 9 位机构参与者列表供多机构渠道下拉选择；票交所渠道不会进入候选列表。
 * <p><b>关键不变量：</b>渠道代码必须是 6 位数字；同一渠道在列表里只能出现一次。
 */
@Data
public class PublicControlTarget {
    private String channelCode;
    private String participantCode;
    private List<PublicControlBranchOption> participants;
    private String channelName;
    private String channelType;
    private String channelStatus;
    private String memSysStatus;
    private String sessionStatus;
    private boolean internal;
}
