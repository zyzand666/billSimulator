package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.DeliveryAttemptRecord;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.EndorsementRecord;
import com.finance.billsim.domain.GuaranteeRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.OutboxRecord;
import com.finance.billsim.domain.PaymentRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.domain.ProtocolFailureRecord;
import com.finance.billsim.domain.RecourseRecord;
import com.finance.billsim.domain.RediscountApplyRecord;
import com.finance.billsim.domain.TradeBillRecord;
import com.finance.billsim.domain.TradeDealRecord;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 实景报文链路泳道追踪器与票据流转交易星系图的只读聚合查询接口。
 *
 * <p><b>职责契约：</b>持久化边界：本接口仅提供跨表只读聚合查询，不修改任何业务状态，
 * 全部 SQL 遵循 PostgreSQL / GaussDB / Dameng DM8 可移植方言规范。
 */
@Mapper
public interface GraphTraceMapper {

    /** 按业务案例主键查询关联的全部增强报文记录（按时间与主键升序）。 */
    List<MessageRecord> findEnrichedMessagesByBusinessCaseId(
        @Param("businessCaseId") Long businessCaseId
    );

    /** 按会话关联号查询全部增强报文记录。 */
    List<MessageRecord> findEnrichedMessagesByCorrelationId(
        @Param("correlationId") String correlationId
    );

    /** 按根报文主键查询全部增强报文记录。 */
    List<MessageRecord> findEnrichedMessagesByRootMessageId(
        @Param("rootMessageId") Long rootMessageId
    );

    /** 按报文主键集合批量查询增强报文记录。 */
    List<MessageRecord> findEnrichedMessagesByIds(
        @Param("ids") List<Long> ids
    );

    /** 按原报文标识集合查询直接引用它们的下游报文记录。 */
    List<MessageRecord> findEnrichedMessagesByOriginalMessageIds(
        @Param("originalMessageIds") List<String> originalMessageIds
    );

    /** 按报文业务标识集合查询对应的报文记录（用于向上回溯原报文）。 */
    List<MessageRecord> findEnrichedMessagesByMessageIds(
        @Param("messageIds") List<String> messageIds
    );

    /** 按报文主键集合轻量读取载荷审计元数据（体长、签名与加密结果，不加载大体积 XML/字节）。 */
    List<Map<String, Object>> findPayloadMetaByMessageIds(
        @Param("messageIds") List<Long> messageIds
    );

    /** 按报文主键集合读取对应的 Outbox 下行投递任务。 */
    List<OutboxRecord> findOutboxesByMessageIds(
        @Param("messageIds") List<Long> messageIds
    );

    /** 按 Outbox 主键集合读取全部 HTTP 投递尝试记录。 */
    List<DeliveryAttemptRecord> findDeliveryAttemptsByOutboxIds(
        @Param("outboxIds") List<Long> outboxIds
    );

    /** 按主键读取单条协议失败记录。 */
    ProtocolFailureRecord findProtocolFailureById(@Param("id") Long id);

    /** 按关联号或报文标识集合读取相关的协议失败留痕。 */
    List<ProtocolFailureRecord> findProtocolFailuresByRefs(
        @Param("correlationId") String correlationId,
        @Param("messageIds") List<String> messageIds
    );

    /** 读取票据包号下的全部背书记录（按创建顺序）。 */
    List<EndorsementRecord> findEndorsementsByPackageNo(
        @Param("packageNo") String packageNo
    );

    /** 读取票据包号下的全部质押记录（按创建顺序）。 */
    List<PledgeRecord> findPledgesByPackageNo(
        @Param("packageNo") String packageNo
    );

    /** 读取票据包号下的全部解质押记录（按创建顺序）。 */
    List<Map<String, Object>> findPledgeReleasesByPackageNo(
        @Param("packageNo") String packageNo
    );

    /** 读取票据包号下的全部保证记录（按创建顺序）。 */
    List<GuaranteeRecord> findGuaranteesByPackageNo(
        @Param("packageNo") String packageNo
    );

    /** 读取票据包号下的全部贴现记录（按创建顺序）。 */
    List<DiscountRecord> findDiscountsByPackageNo(
        @Param("packageNo") String packageNo
    );

    /** 读取票据包号下的全部贴现赎回记录（按创建顺序）。 */
    List<Map<String, Object>> findDiscountRedemptionsByPackageNo(
        @Param("packageNo") String packageNo
    );

    /** 读取票据包号下的全部付款记录（按创建顺序）。 */
    List<PaymentRecord> findPaymentsByPackageNo(
        @Param("packageNo") String packageNo
    );

    /** 读取票据包号下的全部追索记录（按创建顺序）。 */
    List<RecourseRecord> findRecoursesByPackageNo(
        @Param("packageNo") String packageNo
    );

    /** 读取票据包号关联的全部交易成交单及票据明细行（包含转贴现、质押/买断式回购与再贴现成交）。 */
    List<Map<String, Object>> findTradeDealsWithBillByPackageNo(
        @Param("packageNo") String packageNo
    );

    /** 读取票据包号关联的全部再贴现申请及票据明细行（包含审批中或已生效记录）。 */
    List<Map<String, Object>> findRediscountAppliesWithBillByPackageNo(
        @Param("packageNo") String packageNo
    );

    /** 按成交单编号查询单笔交易成交记录。 */
    TradeDealRecord findTradeDealByDealId(@Param("dealId") String dealId);

    /** 按交易对象查询其票据明细行。 */
    List<TradeBillRecord> findTradeBillsByObject(
        @Param("tradeObjectType") String tradeObjectType,
        @Param("tradeObjectId") Long tradeObjectId
    );

    /** 读取所有企业客户简要名称映射（用于将统一社会信用代码/参与者代码解析为企业中文名称）。 */
    List<Map<String, Object>> findEnterpriseDisplayIndex();

    /** 读取全量渠道简要元数据（含内部渠道标记与渠道名称）。 */
    List<Map<String, Object>> findChannelDisplayIndex();

    /** 读取全量机构参与者简要元数据（参与者代码、渠道代码、机构全称/简称）。 */
    List<Map<String, Object>> findBranchDisplayIndex();
}
