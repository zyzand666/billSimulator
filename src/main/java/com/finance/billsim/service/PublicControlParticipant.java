package com.finance.billsim.service;

import lombok.Value;

/**
 * 公共控制查询查复中已校验的参与者。
 *
 * <p><b>职责契约：</b>业务边界：本类保存查询方或查复方的 6 位业务办理渠道代码、
 * 9 位机构参与者代码和内部模拟标记，供报文组装和下行路由使用。
 * <p><b>结构说明：</b>{@code channelCode} 对应 Qryr/Rspnr 的 MbrId，
 * {@code participantCode} 对应 BrId，{@code internal} 决定是否创建真实 Outbox。
 * <p><b>关键不变量：</b>字段必须来自已校验的配置或业务主体主数据，调用方不得自行拼接。
 */
@Value
public class PublicControlParticipant {
    String channelCode;
    String participantCode;
    boolean internal;
}
