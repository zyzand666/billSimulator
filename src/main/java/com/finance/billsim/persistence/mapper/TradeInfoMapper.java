package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.TradeAttachmentRecord;
import com.finance.billsim.domain.TradeContractRecord;
import com.finance.billsim.domain.TradeInfoListRow;
import com.finance.billsim.domain.TradeInfoRecord;
import com.finance.billsim.domain.TradeInfoExtensionRecord;
import com.finance.billsim.domain.TradeInvoiceRecord;
import com.finance.billsim.domain.TradeOtherVoucherRecord;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 贸易信息登记持久化接口。
 *
 * <p><b>职责契约：</b>只负责贸易信息汇总、合同、发票、其他凭证、附件和 CIM.031
 * 历史报文的读写；业务规则、唯一性和供应链门禁在 TradeInfoService 中实现。
 */
@Mapper
public interface TradeInfoMapper {
    /**
     * 新增一条贸易信息汇总。
     *
     * @param record 贸易信息。
     */
    void insert(TradeInfoRecord record);

    /**
     * 更新贸易信息汇总。
     *
     * @param record 贸易信息。
     */
    void update(TradeInfoRecord record);

    /**
     * 修改贸易信息状态。
     *
     * @param id 主键。
     * @param recordStatus 新状态。
     */
    void updateStatus(
        @Param("id") Long id,
        @Param("recordStatus") String recordStatus
    );

    /**
     * 按票据行为四元键（包号、子票区间、票据行为、行为流水号）查询有效贸易信息。
     *
     * @param packageNo 票据包号。
     * @param subrange 子票区间，不可分包票据为 0。
     * @param billBehavior 票据行为 BB01/BB02。
     * @param billBehaviorSeq 票据行为流水号，出票行为为 0。
     * @return 返回贸易信息；未命中时返回 null。
     */
    TradeInfoRecord findActiveByBehaviorKey(
        @Param("packageNo") String packageNo,
        @Param("subrange") String subrange,
        @Param("billBehavior") String billBehavior,
        @Param("billBehaviorSeq") String billBehaviorSeq
    );

    /**
     * 按票据行为四元键查询最新一条贸易信息（包括已删除）。
     *
     * @param packageNo 票据包号。
     * @param subrange 子票区间。
     * @param billBehavior 票据行为。
     * @param billBehaviorSeq 票据行为流水号。
     * @return 返回贸易信息；未命中时返回 null。
     */
    TradeInfoRecord findLatestByBehaviorKey(
        @Param("packageNo") String packageNo,
        @Param("subrange") String subrange,
        @Param("billBehavior") String billBehavior,
        @Param("billBehaviorSeq") String billBehaviorSeq
    );

    /**
     * 查询票据包下指定票据行为的首条有效贸易信息，供未提供子票区间/流水号的宽松查询使用。
     *
     * @param packageNo 票据包号。
     * @param billBehavior 票据行为。
     * @return 返回贸易信息；未命中时返回 null。
     */
    TradeInfoRecord findFirstActiveByPackageAndBehavior(
        @Param("packageNo") String packageNo,
        @Param("billBehavior") String billBehavior
    );

    /**
     * 查询票据包下指定票据行为的全部有效行为流水号。
     *
     * @param packageNo 票据包号。
     * @param billBehavior 票据行为。
     * @return 返回已占用的行为流水号列表。
     */
    List<String> findActiveBehaviorSeqs(
        @Param("packageNo") String packageNo,
        @Param("billBehavior") String billBehavior
    );

    /**
     * 统计票据行为下的有效贸易信息数量。
     *
     * @param packageNo 票据包号。
     * @param billBehavior 票据行为。
     * @return 返回数量。
     */
    int countActiveByPackageAndBehavior(
        @Param("packageNo") String packageNo,
        @Param("billBehavior") String billBehavior
    );

    /**
     * 按主键查询贸易信息。
     *
     * @param id 主键。
     * @return 返回贸易信息；未命中时返回 null。
     */
    TradeInfoRecord findById(@Param("id") Long id);

    /**
     * 按主键锁定贸易信息，供 OT02/OT03/OT04 串行修改。
     *
     * @param id 主键。
     * @return 返回锁定后的贸易信息；未命中时返回 null。
     */
    TradeInfoRecord findByIdForUpdate(@Param("id") Long id);

    /**
     * 分页查询贸易信息。
     *
     * @param packageNo 票据包号模糊条件。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param billBehavior 票据行为。
     * @param registrationType 登记类型。
     * @param status 记录状态。
     * @param tradeMode 贸易方式。
     * @param company 企业名称或识别代码关键字。
     * @param documentNo 合同/发票/其他凭证编号关键字。
     * @param dateFrom 登记日期起。
     * @param dateTo 登记日期止。
     * @param offset 偏移量。
     * @param limit 每页条数。
     * @return 返回贸易信息列表。
     */
    List<TradeInfoListRow> findPage(
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("billBehavior") String billBehavior,
        @Param("registrationType") String registrationType,
        @Param("status") String status,
        @Param("tradeMode") String tradeMode,
        @Param("company") String company,
        @Param("documentNo") String documentNo,
        @Param("dateFrom") LocalDate dateFrom,
        @Param("dateTo") LocalDate dateTo,
        @Param("offset") int offset,
        @Param("limit") int limit
    );

    /**
     * 统计贸易信息分页总数。
     *
     * @param packageNo 票据包号模糊条件。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param billBehavior 票据行为。
     * @param registrationType 登记类型。
     * @param status 记录状态。
     * @param tradeMode 贸易方式。
     * @param company 企业名称或识别代码关键字。
     * @param documentNo 合同/发票/其他凭证编号关键字。
     * @param dateFrom 登记日期起。
     * @param dateTo 登记日期止。
     * @return 返回总数。
     */
    long countPage(
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("billBehavior") String billBehavior,
        @Param("registrationType") String registrationType,
        @Param("status") String status,
        @Param("tradeMode") String tradeMode,
        @Param("company") String company,
        @Param("documentNo") String documentNo,
        @Param("dateFrom") LocalDate dateFrom,
        @Param("dateTo") LocalDate dateTo
    );

    /**
     * 按记录状态汇总当前筛选条件下的贸易信息数量（不叠加状态筛选本身，供状态快捷芯片展示）。
     *
     * @param packageNo 票据包号模糊条件。
     * @param subrangeStart 子票区间起始序号下限。
     * @param subrangeEnd 子票区间截止序号上限。
     * @param billBehavior 票据行为。
     * @param registrationType 登记类型。
     * @param tradeMode 贸易方式。
     * @param company 企业名称或识别代码关键字。
     * @param documentNo 合同/发票/其他凭证编号关键字。
     * @param dateFrom 登记日期起。
     * @param dateTo 登记日期止。
     * @return 返回按状态分组的统计行列表。
     */
    List<Map<String, Object>> countStatusSummary(
        @Param("packageNo") String packageNo,
        @Param("subrangeStart") Long subrangeStart,
        @Param("subrangeEnd") Long subrangeEnd,
        @Param("billBehavior") String billBehavior,
        @Param("registrationType") String registrationType,
        @Param("tradeMode") String tradeMode,
        @Param("company") String company,
        @Param("documentNo") String documentNo,
        @Param("dateFrom") LocalDate dateFrom,
        @Param("dateTo") LocalDate dateTo
    );

    /**
     * 查询指定贸易信息的合同/订单明细。
     *
     * @param tradeInfoId 贸易信息主键。
     * @return 返回明细列表。
     */
    List<TradeContractRecord> findContracts(@Param("tradeInfoId") Long tradeInfoId);

    /**
     * 按合同编号查询明细。
     *
     * @param tradeInfoId 贸易信息主键。
     * @param contNo 合同编号。
     * @return 返回明细；未命中时返回 null。
     */
    TradeContractRecord findContract(
        @Param("tradeInfoId") Long tradeInfoId,
        @Param("contNo") String contNo
    );

    /**
     * 新增合同明细。
     *
     * @param record 合同明细。
     */
    void insertContract(TradeContractRecord record);

    /**
     * 更新合同明细。
     *
     * @param record 合同明细。
     */
    void updateContract(TradeContractRecord record);

    /**
     * 删除合同明细。
     *
     * @param tradeInfoId 贸易信息主键。
     * @param contNo 合同编号。
     */
    void deleteContract(
        @Param("tradeInfoId") Long tradeInfoId,
        @Param("contNo") String contNo
    );

    /**
     * 查询指定贸易信息的发票明细。
     *
     * @param tradeInfoId 贸易信息主键。
     * @return 返回明细列表。
     */
    List<TradeInvoiceRecord> findInvoices(@Param("tradeInfoId") Long tradeInfoId);

    /**
     * 按发票代码和号码查询明细。
     *
     * @param tradeInfoId 贸易信息主键。
     * @param invoiceCode 发票代码。
     * @param invoiceNo 发票号码。
     * @return 返回明细；未命中时返回 null。
     */
    TradeInvoiceRecord findInvoice(
        @Param("tradeInfoId") Long tradeInfoId,
        @Param("invoiceCode") String invoiceCode,
        @Param("invoiceNo") String invoiceNo
    );

    /**
     * 新增发票明细。
     *
     * @param record 发票明细。
     */
    void insertInvoice(TradeInvoiceRecord record);

    /**
     * 更新发票明细。
     *
     * @param record 发票明细。
     */
    void updateInvoice(TradeInvoiceRecord record);

    /**
     * 删除发票明细。
     *
     * @param tradeInfoId 贸易信息主键。
     * @param invoiceCode 发票代码。
     * @param invoiceNo 发票号码。
     */
    void deleteInvoice(
        @Param("tradeInfoId") Long tradeInfoId,
        @Param("invoiceCode") String invoiceCode,
        @Param("invoiceNo") String invoiceNo
    );

    /**
     * 查询指定贸易信息的其他凭证明细。
     *
     * @param tradeInfoId 贸易信息主键。
     * @return 返回明细列表。
     */
    List<TradeOtherVoucherRecord> findOtherVouchers(
        @Param("tradeInfoId") Long tradeInfoId
    );

    /**
     * 按凭证编号查询明细。
     *
     * @param tradeInfoId 贸易信息主键。
     * @param voucherNo 凭证编号。
     * @return 返回明细；未命中时返回 null。
     */
    TradeOtherVoucherRecord findOtherVoucher(
        @Param("tradeInfoId") Long tradeInfoId,
        @Param("voucherNo") String voucherNo
    );

    /**
     * 新增其他凭证明细。
     *
     * @param record 其他凭证明细。
     */
    void insertOtherVoucher(TradeOtherVoucherRecord record);

    /**
     * 更新其他凭证明细。
     *
     * @param record 其他凭证明细。
     */
    void updateOtherVoucher(TradeOtherVoucherRecord record);

    /**
     * 删除其他凭证明细。
     *
     * @param tradeInfoId 贸易信息主键。
     * @param voucherNo 凭证编号。
     */
    void deleteOtherVoucher(
        @Param("tradeInfoId") Long tradeInfoId,
        @Param("voucherNo") String voucherNo
    );

    /**
     * 查询指定贸易信息的全部附件编号。
     *
     * @param tradeInfoId 贸易信息主键。
     * @return 返回附件列表。
     */
    List<TradeAttachmentRecord> findAttachments(
        @Param("tradeInfoId") Long tradeInfoId
    );

    /**
     * 新增附件编号。
     *
     * @param record 附件记录。
     */
    void insertAttachment(TradeAttachmentRecord record);

    /**
     * 删除指定单据的全部附件编号。
     *
     * @param tradeInfoId 贸易信息主键。
     * @param documentType 单据类型。
     * @param documentNo 单据编号。
     */
    void deleteAttachmentsByDocument(
        @Param("tradeInfoId") Long tradeInfoId,
        @Param("documentType") String documentType,
        @Param("documentNo") String documentNo
    );

    /**
     * 删除指定贸易信息的全部附件编号。
     *
     * @param tradeInfoId 贸易信息主键。
     */
    void deleteAttachmentsByTradeInfo(@Param("tradeInfoId") Long tradeInfoId);

    /**
     * 查询指定贸易信息的扩展属性。
     *
     * @param tradeInfoId 贸易信息主键。
     * @return 返回扩展属性列表，按原始顺序排列。
     */
    List<TradeInfoExtensionRecord> findExtensions(
        @Param("tradeInfoId") Long tradeInfoId
    );

    /**
     * 新增扩展属性。
     *
     * @param record 扩展属性记录。
     */
    void insertExtension(TradeInfoExtensionRecord record);

    /**
     * 删除指定贸易信息的全部扩展属性。
     *
     * @param tradeInfoId 贸易信息主键。
     */
    void deleteExtensionsByTradeInfo(@Param("tradeInfoId") Long tradeInfoId);

    /**
     * 统计同一发票代码和号码在有效贸易信息中的重复使用次数。
     *
     * @param invoiceCode 发票代码。
     * @param invoiceNo 发票号码。
     * @return 返回使用次数。
     */
    int countInvoiceUsage(
        @Param("invoiceCode") String invoiceCode,
        @Param("invoiceNo") String invoiceNo
    );

    /**
     * 批量统计多张发票在有效贸易信息中的重复使用次数，避免详情页逐条 N+1 查询。
     *
     * @param invoices 待统计的发票明细列表，调用前需确保非空。
     * @return 返回包含 invoice_code、invoice_no 与 usage_count 的统计行列表。
     */
    List<Map<String, Object>> countInvoiceUsages(
        @Param("invoices") List<TradeInvoiceRecord> invoices
    );

    /**
     * 查询票据包号下的 CIM.031.001 历史报文。
     *
     * @param packageNo 票据包号。
     * @return 返回报文列表，按主键倒序。
     */
    List<MessageRecord> findRegistrationMessages(
        @Param("packageNo") String packageNo
    );

    /**
     * 查询票据包号下的全部贸易信息关联报文（CIM.031、CIM.032、CIM.033 及对应 CIM.001 回执）。
     *
     * @param packageNo 票据包号。
     * @return 返回按接收时间倒序排列的关联报文列表，最多 100 条。
     */
    List<MessageRecord> findTradeMessages(
        @Param("packageNo") String packageNo
    );

    /**
     * 查询贸易信息主表当前最大主键，供独立发号序列启动或首次写入前校准水位。
     *
     * <p>实现要点：使用 `COALESCE(MAX(id), 0)` 兼容 PostgreSQL、达梦 DM8、GaussDB 和 H2 空表场景。
     *
     * @return 当前最大主键，无记录时返回 0。
     */
    long findMaxId();

    /**
     * 查询贸易合同子表当前最大主键，供独立发号序列校准水位。
     *
     * <p>实现要点：使用 `COALESCE(MAX(id), 0)` 避免空表返回 null。
     *
     * @return 当前最大主键，无记录时返回 0。
     */
    long findMaxContractId();

    /**
     * 查询贸易发票子表当前最大主键，供独立发号序列校准水位。
     *
     * <p>实现要点：使用 `COALESCE(MAX(id), 0)` 避免空表返回 null。
     *
     * @return 当前最大主键，无记录时返回 0。
     */
    long findMaxInvoiceId();

    /**
     * 查询其他贸易凭证子表当前最大主键，供独立发号序列校准水位。
     *
     * <p>实现要点：使用 `COALESCE(MAX(id), 0)` 避免空表返回 null。
     *
     * @return 当前最大主键，无记录时返回 0。
     */
    long findMaxOtherVoucherId();

    /**
     * 查询贸易附件子表当前最大主键，供独立发号序列校准水位。
     *
     * <p>实现要点：使用 `COALESCE(MAX(id), 0)` 避免空表返回 null。
     *
     * @return 当前最大主键，无记录时返回 0。
     */
    long findMaxAttachmentId();

    /**
     * 查询贸易扩展属性子表当前最大主键，供独立发号序列校准水位。
     *
     * <p>实现要点：使用 `COALESCE(MAX(id), 0)` 避免空表返回 null。
     *
     * @return 当前最大主键，无记录时返回 0。
     */
    long findMaxExtensionId();
}
