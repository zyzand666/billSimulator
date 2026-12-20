package com.finance.billsim.service;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 业务办理渠道下辖的单个有效 9 位机构参与者候选项。
 *
 * <p><b>职责契约：</b>接口边界：供公共控制弹窗在单渠道多机构参与者场景下提供二级下拉选择，
 * 避免仅带出首个机构参与者而要求人工手输。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PublicControlBranchOption {
    private String participantCode;
    private String participantName;
}
