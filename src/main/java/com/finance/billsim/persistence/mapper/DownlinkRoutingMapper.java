package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.DevWorkstationRecord;
import com.finance.billsim.domain.DownlinkLineageRecord;
import com.finance.billsim.domain.DownlinkRouteRuleRecord;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 同渠道智能下行路由持久化（工作站名片、分流规则/票据包认领、血缘染色映射）。
 */
@Mapper
public interface DownlinkRoutingMapper {
    List<DevWorkstationRecord> findAllWorkstations();

    DevWorkstationRecord findWorkstationById(@Param("id") Long id);

    List<DevWorkstationRecord> findEnabledWorkstationsByIp(@Param("workstationIp") String workstationIp);

    List<DevWorkstationRecord> findEnabledWorkstationsByDevName(@Param("devName") String devName);

    void insertWorkstation(DevWorkstationRecord record);

    int updateWorkstation(DevWorkstationRecord record);

    int deleteWorkstation(@Param("id") Long id);

    List<DownlinkRouteRuleRecord> findAllRules(@Param("ruleType") String ruleType);

    List<DownlinkRouteRuleRecord> findEnabledRulesByType(@Param("ruleType") String ruleType);

    DownlinkRouteRuleRecord findRuleById(@Param("id") Long id);

    List<DownlinkRouteRuleRecord> findBillClaimsByPackageNo(@Param("packageNo") String packageNo);

    DownlinkRouteRuleRecord findBillClaimByPackageAndChannel(
        @Param("packageNo") String packageNo,
        @Param("channelCode") String channelCode
    );

    void insertRule(DownlinkRouteRuleRecord record);

    int updateRule(DownlinkRouteRuleRecord record);

    int deleteRule(@Param("id") Long id);

    int deleteRulesByWorkstation(@Param("workstationId") Long workstationId);

    DownlinkLineageRecord findLineageByCaseId(@Param("businessCaseId") Long businessCaseId);

    List<DownlinkLineageRecord> findLineagesByCaseId(@Param("businessCaseId") Long businessCaseId);

    DownlinkLineageRecord findLineageByCaseIdAndChannel(
        @Param("businessCaseId") Long businessCaseId,
        @Param("sourceChannelCode") String sourceChannelCode
    );

    DownlinkLineageRecord findLineageByRootMessageId(@Param("rootMessageInstanceId") Long rootMessageInstanceId);

    List<DownlinkLineageRecord> findLineagesByRootMessageId(@Param("rootMessageInstanceId") Long rootMessageInstanceId);

    DownlinkLineageRecord findLineageByRootMessageIdAndChannel(
        @Param("rootMessageInstanceId") Long rootMessageInstanceId,
        @Param("sourceChannelCode") String sourceChannelCode
    );

    List<DownlinkLineageRecord> findRecentLineages(@Param("limit") int limit);

    void insertLineage(DownlinkLineageRecord record);

    int deleteLineage(@Param("id") Long id);

    int deleteLineagesByWorkstation(@Param("workstationId") Long workstationId);

    int clearAllLineages();
}
