package com.finance.billsim.service;

import lombok.Data;

/**
 * 业务主体通知弹窗可选择的已报备金融机构。
 *
 * <p><b>职责契约：</b>接口边界：本类只汇总渠道主数据和已报备机构数量，供前端下拉展示和默认值回填，
 * 不参与内部/外部路由判断。
 * <p><b>结构说明：</b>字段包括渠道代码、名称、规范化类别和状态、清算信息、内部模拟标记和机构数量。
 * <p><b>关键不变量：</b>只返回至少存在一个有效机构参与者的渠道，票交所渠道不进入候选列表。
 */
@Data
public class BusinessSubjectNotificationTarget {
    private String channelCode;
    private String channelName;
    private String channelType;
    private String channelStatus;
    private String socCode;
    private String clearingBankCode;
    private String clearingMode;
    private String settlementConfirmation;
    private boolean internal;
    private int participantCount;
}
