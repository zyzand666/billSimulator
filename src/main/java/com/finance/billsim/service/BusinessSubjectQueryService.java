package com.finance.billsim.service;

import com.finance.billsim.domain.EnterpriseCustomerRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 业务主体只读查询服务。
 *
 * <p><b>职责契约：</b>只读查询边界：按企业主键聚合企业报备、票据账户、结算账户和最近变更事件，
 * 不修改主数据，也不替代管理服务执行删除或通知校验。
 * <p><b>结构说明：</b>对外入口为 `enterpriseDetail`；内部依赖 `BusinessSubjectMapper` 读取主数据。
 * <p><b>关键不变量：</b>企业不存在时返回空 Map，调用方按 404 处理；事件只取最近 5 条，完整历史由变更历史分页查询。
 */
@Service
public class BusinessSubjectQueryService {
    private static final int RECENT_EVENT_LIMIT = 5;

    private final BusinessSubjectMapper subjectMapper;

    /**
     * 构造查询服务并保存只读 Mapper 依赖。
     *
     * @param subjectMapper 业务主体主数据 Mapper。
     */
    public BusinessSubjectQueryService(BusinessSubjectMapper subjectMapper) {
        this.subjectMapper = subjectMapper;
    }

    /**
     * 按企业主键读取企业报备详情。
     *
     * <p>实现要点：一次读取企业主档、票据账户、结算账户和最近 5 条企业变更事件；
     * 企业不存在时返回空 Map，由 HTTP 层转换为 404。
     *
     * @param id 企业主数据主键。
     *
     * @return 返回企业、票据账户、结算账户和最近事件的只读视图；企业不存在时返回空 Map。
     */
    public Map<String, Object> enterpriseDetail(Long id) {
        EnterpriseCustomerRecord enterprise = subjectMapper.findEnterpriseById(id);
        if (enterprise == null) {
            return Collections.emptyMap();
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("enterprise", enterprise);
        result.put(
            "ticketAccounts",
            subjectMapper.findTicketAccountsByEnterpriseIds(Collections.singletonList(id))
        );
        result.put(
            "settlementAccounts",
            subjectMapper.findSettlementAccountsByEnterpriseId(id)
        );
        result.put(
            "attachments",
            subjectMapper.findAttachmentsByEnterpriseId(id)
        );
        result.put(
            "supplements",
            subjectMapper.findSupplementsByEnterpriseId(id)
        );
        result.put(
            "activeManagementAccounts",
            subjectMapper.findActiveManagementAccountsByEnterpriseId(id)
        );
        // 企业变更事件的 entity_key 采用“渠道代码:统一社会信用代码”，不是业务主体识别码。
        String eventKey = enterprise.getBusinessChannelCode()
            + ":"
            + enterprise.getSocCode();
        result.put(
            "events",
            subjectMapper.findEventPage(
                0,
                RECENT_EVENT_LIMIT,
                null,
                "ENTERPRISE",
                eventKey,
                null,
                null
            )
        );
        return result;
    }
}
