package com.finance.billsim.web;

import java.util.List;
import lombok.Data;

/**
 * 前端发起上行 `MEM.007.001`（企业参与者信息维护申请）的请求体。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类承载 `CC00` 新增、`CC01` 分项维护（`SC01`–`SC06`，`OT02`/`OT03`）及
 * `CC02` 注销的全部页面要素，由 `BusinessSubjectUplinkAdminService` 组装为标准 `up/MEM.007.001` 报文并走统一入站。
 */
@Data
public class Mem007UplinkRequest {
    /** 登记申请业务办理渠道代码（6 位数字，写入 RgstInf/AppBrId）。 */
    private String channelCode;
    /** 申请日期（yyyy-MM-dd，留空默认当前票交所业务日期）。 */
    private String applyDate;
    /** 企业维护类型（CC00 新增 / CC01 维护 / CC02 注销）。 */
    private String changeCategory;
    /** 企业维护子类（CC01 必填：SC01–SC06）。 */
    private String subChangeCategory;
    /** 子类操作类型（CC01 必填：OT02 修改 / OT03 删除）。 */
    private String subOperType;
    /** 业务备注（BusiInf/Note，可选）。 */
    private String note;

    // CorpAttr 企业基本信息
    private String socCode;
    private String customerName;
    private String lccCode;
    private String leiCode;
    private String email;
    private String registeredAddress;
    private String mainBusinessAddress;

    // CorpProp 企业属性信息（SC02）
    private String corpScale;
    private String industryCode;
    private String agricultureFlag;
    private String greenFlag;
    private String corpType;
    private String techFlag;

    // CorpCdtRatgsInf 企业信用评级（SC03）
    private String creditRating;
    private String ratingSubject;
    private String ratingDueDate;

    // CorpAcctInf 结算账户列表（SC04）
    private List<AccountItem> accounts;

    // PsnInf 法定代表人信息（SC05）
    private String legalRepName;
    private String legalRepDocType;
    private String legalRepDocNo;

    // AttInfCol 附件信息集合（SC06）
    private List<AttachmentItem> attachments;

    /**
     * 单条企业结算账户维护项，对应 `CorpAcctInf`。
     */
    @Data
    public static class AccountItem {
        private String acctOperTp;
        private String acctName;
        private String acctNo;
        private String acctSvcr;
        private String acctType;
        private String acctFctvDt;
        private String acctDueDt;
        private String agentName;
        private String agentPhone;
        private String agentDocType;
        private String agentCertiNum;
        private String autoClsFlag;
    }

    /**
     * 单条企业附件登记项，对应 `AttInfCol/AttInf`。
     */
    @Data
    public static class AttachmentItem {
        private String attType;
        private String attBtNo;
    }
}
