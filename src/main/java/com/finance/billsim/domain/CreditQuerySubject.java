package com.finance.billsim.domain;

import java.util.List;
import java.util.Map;
import lombok.Data;

/**
 * 支付信用查询的被查询主体。
 *
 * <p><b>职责契约：</b>数据载体边界：本类只保存 MEM.011 解析出的企业或机构主体，
 * 信用金额和报文组装由服务层与协议层完成。
 * <p><b>结构说明：</b>字段包括渠道代码、主体识别代码、企业和机构主数据，以及可选的跨渠道信用评级和有效增信记录；
 * 企业和机构二选一。
 * <p><b>关键不变量：</b>不能同时为空；机构主体使用 9 位机构参与者代码作为 PtcptId。
 */
@Data
public class CreditQuerySubject {
    private String channelCode;
    private String participantIdentifier;
    private EnterpriseCustomerRecord enterprise;
    private BranchParticipantRecord branch;
    private List<EnterpriseCustomerRecord> ratingRecords;
    private List<Map<String, Object>> creditEnhancements;
}
