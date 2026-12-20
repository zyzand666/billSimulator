package com.finance.billsim.service;

import lombok.Value;

/**
 * 替渠道一键连续执行 PKM.001.001 与 PKM.003.001 的汇总结果。
 *
 * <p><b>职责契约：</b>接口边界：依次返回第一步系统公钥申请结果和第二步渠道公钥登记结果，
 * 使页面能完整展示全链路状态及全部上行/应答报文入口。
 * <p><b>结构说明：</b>{@code completed} 仅在两步均被票交所处理完成时为 true；
 * 当第一步 PKM.001 被拒绝时，第二步不再执行且 {@code pkm003Result} 为 null。
 * <p><b>关键不变量：</b>两步均通过真实入站报文管道执行，不绕过任何安全门禁或签名校验。
 */
@Value
public class PkmOnboardingResult {
    String channelCode;
    boolean completed;
    String summaryMessage;
    PkmSubmissionResult pkm001Result;
    PkmSubmissionResult pkm003Result;
}
