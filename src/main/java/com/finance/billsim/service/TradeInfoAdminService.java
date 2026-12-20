package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.TradeAttachmentRecord;
import com.finance.billsim.domain.TradeContractRecord;
import com.finance.billsim.domain.TradeInfoListRow;
import com.finance.billsim.domain.TradeInfoRecord;
import com.finance.billsim.domain.TradeInfoExtensionRecord;
import com.finance.billsim.domain.TradeInvoiceRecord;
import com.finance.billsim.domain.TradeOtherVoucherRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.TradeInfoMapper;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 贸易信息管理端查询服务。
 *
 * <p><b>职责契约：</b>只提供分页和详情只读视图，把贸易信息汇总、合同、发票、
 * 其他凭证、附件、发票使用次数和 CIM.031 历史报文组装为管理端返回对象；
 * 不修改登记数据，也不替代贸易信息登记服务的业务校验。
 */
@Service
public class TradeInfoAdminService {
    private static final int MAX_PAGE_SIZE = 500;

    private final TradeInfoMapper tradeInfoMapper;
    private final BusinessMapper businessMapper;

    /**
     * 构造贸易信息管理端查询服务。
     *
     * @param tradeInfoMapper 贸易信息持久化接口。
     * @param businessMapper 票据持久化接口。
     */
    public TradeInfoAdminService(
        TradeInfoMapper tradeInfoMapper,
        BusinessMapper businessMapper
    ) {
        this.tradeInfoMapper = tradeInfoMapper;
        this.businessMapper = businessMapper;
    }

    /**
     * 分页查询贸易信息。
     *
     * @param page 页码，从 0 开始。
     * @param size 每页条数。
     * @param packageNo 票据包号。
     * @param subrangeStart 子票区间起始下限。
     * @param subrangeEnd 子票区间截止上限。
     * @param billBehavior 票据行为。
     * @param registrationType 登记类型。
     * @param status 记录状态。
     * @param tradeMode 贸易方式。
     * @param company 企业关键字。
     * @param documentNo 单据编号关键字。
     * @param dateFrom 登记日期起。
     * @param dateTo 登记日期止。
     * @return 返回分页视图。
     */
    public Map<String, Object> page(
        int page,
        int size,
        String packageNo,
        Long subrangeStart,
        Long subrangeEnd,
        String billBehavior,
        String registrationType,
        String status,
        String tradeMode,
        String company,
        String documentNo,
        LocalDate dateFrom,
        LocalDate dateTo
    ) {
        int safePage = Math.max(page, 0);
        int safeSize = size <= 0 ? 20 : Math.min(size, MAX_PAGE_SIZE);
        String trimmedPackageNo = trim(packageNo);
        String trimmedBehavior = trim(billBehavior);
        String trimmedRegistrationType = trim(registrationType);
        String trimmedStatus = trim(status);
        String trimmedTradeMode = trim(tradeMode);
        String trimmedCompany = trim(company);
        String trimmedDocumentNo = trim(documentNo);
        long total = tradeInfoMapper.countPage(
            trimmedPackageNo,
            subrangeStart,
            subrangeEnd,
            trimmedBehavior,
            trimmedRegistrationType,
            trimmedStatus,
            trimmedTradeMode,
            trimmedCompany,
            trimmedDocumentNo,
            dateFrom,
            dateTo
        );
        List<TradeInfoListRow> items = tradeInfoMapper.findPage(
            trimmedPackageNo,
            subrangeStart,
            subrangeEnd,
            trimmedBehavior,
            trimmedRegistrationType,
            trimmedStatus,
            trimmedTradeMode,
            trimmedCompany,
            trimmedDocumentNo,
            dateFrom,
            dateTo,
            safePage * safeSize,
            safeSize
        );
        Map<String, Long> summary = buildStatusSummary(
            tradeInfoMapper.countStatusSummary(
                trimmedPackageNo,
                subrangeStart,
                subrangeEnd,
                trimmedBehavior,
                trimmedRegistrationType,
                trimmedTradeMode,
                trimmedCompany,
                trimmedDocumentNo,
                dateFrom,
                dateTo
            )
        );
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("items", items);
        result.put("total", total);
        result.put("summary", summary);
        result.put("page", safePage);
        result.put("size", safeSize);
        return result;
    }

    /**
     * 查询贸易信息详情。
     *
     * @param id 贸易信息主键。
     * @return 返回详情视图；记录不存在时返回 null。
     */
    public Map<String, Object> detail(Long id) {
        TradeInfoRecord record = tradeInfoMapper.findById(id);
        if (record == null) {
            return null;
        }
        List<TradeContractRecord> contracts =
            tradeInfoMapper.findContracts(id);
        List<TradeInvoiceRecord> invoices =
            tradeInfoMapper.findInvoices(id);
        List<TradeOtherVoucherRecord> otherVouchers =
            tradeInfoMapper.findOtherVouchers(id);
        List<TradeAttachmentRecord> attachments =
            tradeInfoMapper.findAttachments(id);
        List<TradeInfoExtensionRecord> extensions =
            tradeInfoMapper.findExtensions(id);
        List<MessageRecord> messages =
            tradeInfoMapper.findTradeMessages(record.getPackageNo());
        Map<Long, Integer> invoiceUsage = resolveInvoiceUsage(invoices);
        BillRecord bill = record.getBillId() == null
            ? businessMapper.findBillByPackageNo(record.getPackageNo())
            : businessMapper.findBillById(record.getBillId());
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("record", record);
        result.put("bill", bill);
        result.put("contracts", contracts);
        result.put("invoices", invoices);
        result.put("otherVouchers", otherVouchers);
        result.put("attachments", attachments);
        result.put("extensions", extensions);
        result.put("messages", messages);
        result.put("invoiceUsage", invoiceUsage);
        return result;
    }

    private Map<String, Long> buildStatusSummary(
        List<Map<String, Object>> rows
    ) {
        Map<String, Long> summary = new LinkedHashMap<String, Long>();
        summary.put("TOTAL", 0L);
        summary.put("ACTIVE", 0L);
        summary.put("DELETED", 0L);
        if (rows == null || rows.isEmpty()) {
            return summary;
        }
        long total = 0L;
        for (Map<String, Object> row : rows) {
            String statusName = readString(row, "status_name");
            long count = readLong(row, "status_count");
            if (statusName != null && !statusName.isEmpty()) {
                summary.put(statusName, count);
            }
            total += count;
        }
        summary.put("TOTAL", total);
        return summary;
    }

    private Map<Long, Integer> resolveInvoiceUsage(
        List<TradeInvoiceRecord> invoices
    ) {
        Map<Long, Integer> usage = new LinkedHashMap<Long, Integer>();
        if (invoices == null || invoices.isEmpty()) {
            return usage;
        }
        List<Map<String, Object>> rows =
            tradeInfoMapper.countInvoiceUsages(invoices);
        Map<String, Integer> countByKey = new HashMap<String, Integer>();
        if (rows != null) {
            for (Map<String, Object> row : rows) {
                String code = readString(row, "invoice_code");
                String no = readString(row, "invoice_no");
                int count = (int) readLong(row, "usage_count");
                countByKey.put(invoiceKey(code, no), count);
            }
        }
        for (TradeInvoiceRecord invoice : invoices) {
            Integer count = countByKey.get(
                invoiceKey(invoice.getInvoiceCode(), invoice.getInvoiceNo())
            );
            usage.put(invoice.getId(), count == null ? 0 : count);
        }
        return usage;
    }

    private static String invoiceKey(String invoiceCode, String invoiceNo) {
        return (invoiceCode == null ? "" : invoiceCode)
            + "|"
            + (invoiceNo == null ? "" : invoiceNo);
    }

    private static String readString(Map<String, Object> row, String column) {
        Object value = readColumn(row, column);
        return value == null ? null : String.valueOf(value);
    }

    private static long readLong(Map<String, Object> row, String column) {
        Object value = readColumn(row, column);
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return 0L;
        }
    }

    private static Object readColumn(Map<String, Object> row, String column) {
        if (row == null) {
            return null;
        }
        if (row.containsKey(column)) {
            return row.get(column);
        }
        String upper = column.toUpperCase(Locale.ROOT);
        if (row.containsKey(upper)) {
            return row.get(upper);
        }
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            if (entry.getKey() != null
                && entry.getKey().equalsIgnoreCase(column)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static String trim(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
