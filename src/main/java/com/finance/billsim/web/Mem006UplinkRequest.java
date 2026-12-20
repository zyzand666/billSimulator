package com.finance.billsim.web;

import lombok.Data;

/**
 * 前端发起上行 `MEM.006.001`（机构参与者信息维护申请）的请求体。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类承载页面表单提交的机构维护字段，字段校验与 XML 组装由
 * `BusinessSubjectUplinkAdminService` 统一完成，并经由 `InboundMessageService` 执行标准入站校验与处理。
 */
@Data
public class Mem006UplinkRequest {
    /** 业务办理渠道代码（6 位数字，写入 Brinfo/MbrId 与传输头发送方）。 */
    private String channelCode;
    /** 维护机构参与者代码（9 位数字，写入 Brinfo/MainBrId）。 */
    private String participantCode;
    /** 法定代表人或负责人（CorpRep，可选）。 */
    private String legalRepresentative;
    /** 注册资本（亿元，RegCap，可选）。 */
    private String registeredCapital;
    /** 机构地址（Addr，可选）。 */
    private String address;
    /** 联系人（Attn，可选）。 */
    private String contactName;
    /** 联系电话（Tel，可选）。 */
    private String contactPhone;
    /** 传真（FxCd，可选）。 */
    private String fax;
    /** 邮编（ZpCd，可选）。 */
    private String postCode;
    /** 备注（Note，可选）。 */
    private String note;
    /** 联系邮箱（Email，可选）。 */
    private String email;
    /** 20 位 LEI 码（可选，写入 ExtInfs/LEIcode）。 */
    private String leiCode;
}
