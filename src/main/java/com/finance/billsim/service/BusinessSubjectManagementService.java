package com.finance.billsim.service;

import com.finance.billsim.domain.EnterpriseCustomerRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 业务主体主数据管理操作。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `subjectMapper`；主要入口包括 `BusinessSubjectManagementService`、`deleteEnterprise`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class BusinessSubjectManagementService {
    private final BusinessSubjectMapper subjectMapper;

    /**
     * 构造 `BusinessSubjectManagementService` 并保存运行期协作者。注入内容包括：主体持久化接口，用于读取或写入相关表
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param subjectMapper 主体持久化接口，用于读取或写入相关表。
     */
    public BusinessSubjectManagementService(BusinessSubjectMapper subjectMapper) {
        this.subjectMapper = subjectMapper;
    }

    /**
     * 删除或失效`deleteEnterprise`记录，同时保持账户、企业或业务案例的关联约束。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param enterpriseId 企业业务标识。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    @Transactional
    public Map<String, Object> deleteEnterprise(Long enterpriseId) {
        EnterpriseCustomerRecord enterprise = subjectMapper.findEnterpriseById(enterpriseId);
        if (enterprise == null) {
            throw new BusinessValidationException(
                "ENTERPRISE_NOT_FOUND",
                "企业报备记录不存在：" + enterpriseId
            );
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("id", enterprise.getId());
        result.put("businessChannelCode", enterprise.getBusinessChannelCode());
        result.put("socCode", enterprise.getSocCode());
        result.put("customerName", enterprise.getCustomerName());
        result.put(
            "deletedActiveManagementAccounts",
            subjectMapper.deleteActiveManagementAccountsByEnterpriseId(enterpriseId)
        );
        result.put(
            "deletedAttachments",
            subjectMapper.deleteAttachmentsByEnterpriseId(enterpriseId)
        );
        result.put(
            "deletedSupplements",
            subjectMapper.deleteSupplementsByEnterpriseId(enterpriseId)
        );
        result.put(
            "deletedSettlementAccounts",
            subjectMapper.deleteSettlementAccountsByEnterpriseId(enterpriseId)
        );
        result.put(
            "deletedTicketAccounts",
            subjectMapper.deleteTicketAccountsByEnterpriseId(enterpriseId)
        );
        result.put(
            "deletedEnterprises",
            subjectMapper.deleteEnterpriseById(enterpriseId)
        );
        return result;
    }
}
