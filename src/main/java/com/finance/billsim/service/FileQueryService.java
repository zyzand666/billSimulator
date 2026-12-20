package com.finance.billsim.service;

import com.finance.billsim.domain.FileArtifactRecord;
import com.finance.billsim.domain.DayEndRunRecord;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.ClearingRequestRecord;
import com.finance.billsim.domain.FileJobRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.ReconciliationDetailRecord;
import com.finance.billsim.domain.ReconciliationRunRecord;
import com.finance.billsim.persistence.mapper.FileMapper;
import com.finance.billsim.persistence.mapper.DayEndMapper;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.PaymentMapper;
import java.util.Collections;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 批量文件和对账运行查询服务。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `fileMapper`、`normalize`；主要入口包括 `FileQueryService`、`pageFiles`、`fileDetail`、`pageReconciliations`、`reconciliationDetail`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class FileQueryService {
    private final FileMapper fileMapper;
    private final DayEndMapper dayEndMapper;
    private final BusinessMapper businessMapper;
    private final MessageMapper messageMapper;
    private final PaymentMapper paymentMapper;

    /**
     * 构造 `FileQueryService` 并保存运行期协作者。注入内容包括：file持久化接口，用于读取或写入相关表
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param fileMapper file持久化接口，用于读取或写入相关表。
     * @param dayEndMapper 日终运行查询接口。
     * @param businessMapper 票据主档查询接口。
     * @param messageMapper 报文实例查询接口。
     * @param paymentMapper 清算交收单查询接口。
     */
    public FileQueryService(
        FileMapper fileMapper, DayEndMapper dayEndMapper, BusinessMapper businessMapper,
        MessageMapper messageMapper, PaymentMapper paymentMapper
    ) {
        this.fileMapper = fileMapper;
        this.dayEndMapper = dayEndMapper;
        this.businessMapper = businessMapper;
        this.messageMapper = messageMapper;
        this.paymentMapper = paymentMapper;
    }

    /**
     * 按对账文件的业务键精确定位当前保留的本地来源。
     *
     * <p>实现要点：校验差异归属，按对账类型匹配报文方向和标识、票据区间或清算交收单。
     *
     * @param runId 对账运行号。
     * @param differenceId 该次对账的差异主键。
     * @return 报文实例号或票据主键，无法匹配时为空。
     */
    public Map<String, Long> reconciliationSource(Long runId, Long differenceId) {
        ReconciliationDetailRecord difference = fileMapper.findReconciliationDetail(differenceId);
        ReconciliationRunRecord run = fileMapper.findReconciliationRun(runId);
        if (difference == null || run == null || !runId.equals(difference.getReconciliationRunId())) {
            return Collections.emptyMap();
        }
        String businessKey = difference.getBusinessKey();
        if (businessKey == null || businessKey.isEmpty()) {
            return Collections.emptyMap();
        }
        String[] key = businessKey.split("\\|", -1);
        switch (run.getReconType()) {
            case "MESSAGE_RECONCILIATION":
                if (key.length == 2 && ("1".equals(key[0]) || "2".equals(key[0]))) {
                    MessageRecord message = messageMapper.findByMessageId(key[1]);
                    String direction = "2".equals(key[0]) ? "U" : "D";
                    if (message != null && direction.equals(message.getDirection())) {
                        return Collections.singletonMap("messageInstanceId", message.getId());
                    }
                }
                break;
            case "SETTLED_BILL":
            case "PROMPT_PAYMENT_UNPAID":
                if (key.length == 2) {
                    return findBillSource(key[0], key[1]);
                }
                break;
            case "CLEARING_SETTLEMENT_DETAIL":
                ClearingRequestRecord clearing = paymentMapper.findClearingByDeliveryOrderNo(businessKey);
                if (clearing != null) {
                    return findBillSource(clearing.getPackageNo(), clearing.getSubrange());
                }
                break;
            default:
                break;
        }
        return Collections.emptyMap();
    }

    /**
     * 子票区间按数值比对，兼容对账文件中保留的前导零。
     *
     * <p>实现要点：校验起止序号格式，在同包票据中同时匹配两个端点。
     *
     * @param packageNo 对账记录中的票据包号，用于限定票据候选。
     * @param subrange 对账文件中的子票区间，含起止序号。
     * @return 精确区间对应的票据主键，无匹配时为空。
     */
    private Map<String, Long> findBillSource(String packageNo, String subrange) {
        if (packageNo == null || subrange == null || !subrange.matches("[0-9]{1,12},[0-9]{1,12}")) {
            return Collections.emptyMap();
        }
        String[] endpoints = subrange.split(",");
        Long start = Long.valueOf(endpoints[0]);
        Long end = Long.valueOf(endpoints[1]);
        for (BillRecord bill : businessMapper.findBillsByPackageNo(packageNo)) {
            if (start.equals(bill.getRangeStartNo()) && end.equals(bill.getRangeEndNo())) {
                return Collections.singletonMap("billId", bill.getId());
            }
        }
        return Collections.emptyMap();
    }

    /**
     * 按运行记录自身的业务日期查询日终文件清单。
     *
     * <p>实现要点：核对运行类型后读取启用定义与对应任务，输出原业务日期。
     *
     * @param runId 日终文件运行号。
     * @return 业务日期、状态、启用的文件类型和关联任务，无效运行返回空。
     */
    public Map<String, Object> dayEndFiles(Long runId) {
        DayEndRunRecord run = dayEndMapper.findRunById(runId);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        if (run == null || !DayEndJobCode.DAY_END_FILE_GENERATION.name().equals(run.getJobCode())) {
            return result;
        }
        result.put("runId", run.getId());
        result.put("businessDate", run.getBusinessDate());
        result.put("runStatus", run.getRunStatus());
        result.put("definitions", fileMapper.findDefinitions());
        result.put("jobs", fileMapper.findDayEndFileJobs(
            runId, run.getBusinessDate(), FileGenerationService.dayEndGenerationReason(runId)
        ));
        return result;
    }

    /**
     * 按业务不变量处理`pageFiles`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param page 分页页码，从 0 开始并用于计算 SQL 偏移量。
     * @param size 分页每页记录数。
     * @param businessDate 业务日期业务日期。
     * @param fileType file类型代码。
     * @param jobStatus job状态码。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    public Map<String, Object> pageFiles(
        int page,
        int size,
        LocalDate businessDate,
        String fileType,
        String jobStatus
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 500));
        List<FileJobRecord> items = fileMapper.findJobs(
            safePage * safeSize,
            safeSize,
            businessDate,
            normalize(fileType),
            normalize(jobStatus)
        );
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("items", items);
        result.put(
            "total",
            fileMapper.countJobs(businessDate, normalize(fileType), normalize(jobStatus))
        );
        result.put("page", safePage);
        result.put("size", safeSize);
        return result;
    }

    /**
     * 按业务不变量处理`fileDetail`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param jobId job业务标识。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    public Map<String, Object> fileDetail(Long jobId) {
        FileJobRecord job = fileMapper.findJobById(jobId);
        if (job == null) {
            return new LinkedHashMap<String, Object>();
        }
        FileArtifactRecord artifact = job.getArtifactId() == null
            ? null
            : fileMapper.findArtifactMetaById(job.getArtifactId());
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("job", job);
        result.put("artifact", artifact);
        result.put(
            "transfers",
            artifact == null
                ? new java.util.ArrayList<Object>()
                : fileMapper.findTransfers(artifact.getId())
        );
        return result;
    }

    /**
     * 按业务不变量处理`pageReconciliations`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param page 分页页码，从 0 开始并用于计算 SQL 偏移量。
     * @param size 分页每页记录数。
     * @param businessDate 业务日期业务日期。
     * @param reconStatus recon状态码。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    public Map<String, Object> pageReconciliations(
        int page,
        int size,
        LocalDate businessDate,
        String reconStatus
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 500));
        List<ReconciliationRunRecord> items = fileMapper.findReconciliationRuns(
            safePage * safeSize,
            safeSize,
            businessDate,
            normalize(reconStatus)
        );
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("items", items);
        result.put(
            "total",
            fileMapper.countReconciliationRuns(businessDate, normalize(reconStatus))
        );
        result.put("page", safePage);
        result.put("size", safeSize);
        return result;
    }

    /**
     * 按业务不变量处理`reconciliationDetail`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * @param runId run业务标识。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    public Map<String, Object> reconciliationDetail(Long runId) {
        return reconciliationDetail(runId, null, null);
    }

    public Map<String, Object> reconciliationDetail(
        Long runId,
        Integer diffPage,
        Integer diffSize
    ) {
        ReconciliationRunRecord run = fileMapper.findReconciliationRun(runId);
        if (run == null) {
            return new LinkedHashMap<String, Object>();
        }
        int safePage = diffPage == null ? 0 : Math.max(0, diffPage);
        int safeSize = diffSize == null ? 200 : Math.max(1, Math.min(diffSize, 500));
        long total = fileMapper.countReconciliationDetails(runId);
        List<com.finance.billsim.domain.ReconciliationDetailRecord> differences =
            fileMapper.findReconciliationDetailsPage(runId, safePage * safeSize, safeSize);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("run", run);
        result.put("differences", differences);
        result.put("differencesTotal", total);
        result.put("diffPage", safePage);
        result.put("diffSize", safeSize);
        result.put("differencesTruncated", total > (long) (safePage * safeSize + differences.size()));
        return result;
    }

    /**
     * 确定`normalize`的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String normalize(String value) {
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }
}
