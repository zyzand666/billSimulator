package com.finance.billsim.web;

import com.finance.billsim.domain.DayEndRunRecord;
import com.finance.billsim.service.BusinessDateAdminService;
import com.finance.billsim.service.BusinessDateService;
import com.finance.billsim.service.DayEndBatchService;
import com.finance.billsim.service.DayEndQueryService;
import com.finance.billsim.service.IdeEnvironmentEventBus;
import com.finance.billsim.service.MaturityPromptPaymentService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 日终运行查询、人工触发、重试和取消 API。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只负责请求绑定、管理查询或服务调用，不直接访问数据库，也不替代服务层执行金额、状态和权属校验。
 * <p><b>结构说明：</b>对外 HTTP 动作包括 `DayEndAdminController`、`jobs`、`page`、`detail`、`trigger`、`retry`、`cancel`；返回对象直接决定管理端可观察的数据结构。
 * <p><b>关键不变量：</b>HTTP 层不得吞掉业务错误码；请求参数和服务返回值必须保持可追踪。
 */
@RestController
@RequestMapping("/api/day-end")
public class DayEndAdminController {
    private final DayEndBatchService batchService;
    private final DayEndQueryService queryService;
    private final MaturityPromptPaymentService maturityPromptPaymentService;
    private final BusinessDateService businessDateService;
    private final BusinessDateAdminService businessDateAdminService;
    private IdeEnvironmentEventBus ideEventBus;

    /**
     * 注入可选的 IDE 环境变更事件总线，用于广播日终执行与切日事件。
     *
     * @param ideEventBus IDE 环境变更事件总线。
     */
    @Autowired(required = false)
    public void setIdeEventBus(IdeEnvironmentEventBus ideEventBus) {
        this.ideEventBus = ideEventBus;
    }

    /**
     * 构造 `DayEndAdminController` 并保存运行期协作者。注入内容包括：batch业务组件，用于完成对应的校验、编排或持久化、query业务组件，用于完成对应的校验、编排或持久化
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param batchService batch业务组件，用于完成对应的校验、编排或持久化。
     * @param queryService query业务组件，用于完成对应的校验、编排或持久化。
     * @param maturityPromptPaymentService 到期提示付款批处理服务。
     * @param businessDateService 票交所业务日期服务。
     * @param businessDateAdminService 切日管理编排服务。
     */
    public DayEndAdminController(
        DayEndBatchService batchService,
        DayEndQueryService queryService,
        MaturityPromptPaymentService maturityPromptPaymentService,
        BusinessDateService businessDateService,
        BusinessDateAdminService businessDateAdminService
    ) {
        this.batchService = batchService;
        this.queryService = queryService;
        this.maturityPromptPaymentService = maturityPromptPaymentService;
        this.businessDateService = businessDateService;
        this.businessDateAdminService = businessDateAdminService;
    }

    /**
     * 处理 `jobs` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @return 返回mapstring结果列表；空集合表示查询成功但无匹配记录。
     */
    @GetMapping("/jobs")
    public List<Map<String, Object>> jobs() {
        return queryService.jobs();
    }

    /**
     * 查询指定业务日期的日终看板：每个任务最新一次运行，没有运行的任务返回空节点。
     *
     * <p>实现要点：只读查询，按任务编码补齐六个节点；businessDate 为空时使用服务器业务日期。
     *
     * @param businessDate 业务日期；为空时取当前业务日期。
     *
     * @return 业务日期和按固定顺序排列的任务节点。
     */
    @GetMapping("/pipeline")
    public Map<String, Object> pipeline(
        @RequestParam(name = "businessDate", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate businessDate
    ) {
        return queryService.pipeline(
            businessDate == null ? businessDateService.currentDate() : businessDate
        );
    }

    /**
     * 预览指定业务日期各任务的候选对象数，不写运行和明细。
     *
     * <p>实现要点：复用日终候选查询做只读统计，供人工触发弹窗提示影响范围。
     *
     * @param businessDate 业务日期；为空时取当前业务日期。
     *
     * @return 任务候选数明细和合计。
     */
    @GetMapping("/preview")
    public Map<String, Object> preview(
        @RequestParam(name = "businessDate", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate businessDate
    ) {
        return batchService.preview(
            businessDate == null ? businessDateService.currentDate() : businessDate
        );
    }

    /**
     * 处理 `page` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param page 分页页码，从 0 开始并用于计算 SQL 偏移量。
     * @param size 分页每页记录数。
     * @param jobCode job代码字符串值，具体格式由对应协议字段约束。
     * @param businessDate 业务日期业务日期。
     * @param runStatus run状态码。
     * @param keyword 运行号、触发原因或失败原因中的模糊关键字。
     * @param attention 是否只看失败或部分失败的运行。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    @GetMapping("/runs/page")
    public Map<String, Object> page(
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(name = "size", defaultValue = "20") int size,
        @RequestParam(name = "jobCode", defaultValue = "") String jobCode,
        @RequestParam(name = "businessDate", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate businessDate,
        @RequestParam(name = "runStatus", defaultValue = "") String runStatus,
        @RequestParam(name = "keyword", defaultValue = "") String keyword,
        @RequestParam(name = "attention", defaultValue = "false") boolean attention
    ) {
        return queryService.page(
            page,
            size,
            jobCode,
            businessDate,
            runStatus,
            keyword,
            attention
        );
    }

    /**
     * 处理 `detail` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回 `ResponseEntity<Map<String, Object>>` 类型的处理结果。
     */
    @GetMapping("/runs/{id}")
    public ResponseEntity<Map<String, Object>> detail(
        @PathVariable("id") Long id,
        @RequestParam(name = "itemPage", required = false) Integer itemPage,
        @RequestParam(name = "itemSize", required = false) Integer itemSize
    ) {
        Map<String, Object> detail = queryService.detail(id, itemPage, itemSize);
        return detail.isEmpty()
            ? ResponseEntity.notFound().build()
            : ResponseEntity.ok(detail);
    }

    /**
     * 处理 `trigger` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回dayendrun记录结果列表；空集合表示查询成功但无匹配记录。
     */
    @PostMapping("/runs")
    public List<DayEndRunRecord> trigger(@RequestBody DayEndRunRequest request) {
        List<DayEndRunRecord> runs = batchService.trigger(
            request.getBusinessDate(),
            request.getJobCodes(),
            request.getReason()
        );
        if (ideEventBus != null) {
            ideEventBus.publishGlobal(
                "DAY_END_EXECUTED",
                "WARN",
                "共享环境已执行日终批处理",
                "业务日 " + request.getBusinessDate() + " 共执行 " + runs.size() + " 个日终任务"
                    + (request.getReason() == null ? "" : "（" + request.getReason() + "）")
            );
        }
        return runs;
    }

    /**
     * 切日：必要时先补跑当前业务日缺失的日终收口任务，再推进票交所业务日期并下发营业日调整通知。
     *
     * <p>实现要点：目标日期为空时由服务层取下一营业日；切日失败不改变业务日期。
     *
     * @param request 切日目标、原因和是否补跑收口任务。
     *
     * @return 返回切日前后日期、通知统计、补跑运行和最新业务日期状态。
     */
    @PostMapping("/switch")
    public Map<String, Object> switchBusinessDate(
        @RequestBody BusinessDateSwitchRequest request
    ) {
        Map<String, Object> result = businessDateAdminService.switchBusinessDate(
            request.getTargetDate(),
            request.getReason(),
            request.isRunClosingJobs(),
            "MANUAL",
            "ADMIN"
        );
        if (ideEventBus != null) {
            ideEventBus.publishGlobal(
                "BUSINESS_DATE_CHANGED",
                "CRITICAL",
                "票交所业务日期已切日",
                "当前业务日已切换至 " + businessDateService.currentDate()
                    + (request.getReason() == null ? "" : "（" + request.getReason() + "）")
            );
        }
        return result;
    }

    /**
     * 人工触发到期自动提示付款批处理，便于在仿真环境验证 10:00 自动任务。
     *
     * @param businessDate 业务日期；为空时取当前业务日期。
     *
     * @return 批处理统计。
     */
    @PostMapping("/maturity-prompt/run")
    public Map<String, Object> runMaturityPrompt(
        @RequestParam(name = "businessDate", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate businessDate
    ) {
        return maturityPromptPaymentService.processDueBills(
            businessDate == null ? businessDateService.currentDate() : businessDate
        );
    }

    /**
     * 处理 `retry` HTTP 请求，绑定请求参数、调用对应业务服务并返回响应。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param id 业务记录数据库主键。
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回读取、创建或更新后的 `DayEndRunRecord` 记录。
     */
    @PostMapping("/runs/{id}/retry")
    public DayEndRunRecord retry(
        @PathVariable("id") Long id,
        @RequestParam(name = "reason") String reason
    ) {
        return batchService.retry(id, reason);
    }

    /**
     * 响应 `cancel` 管理操作，调用业务服务改变审批或场景规则状态。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回读取、创建或更新后的 `DayEndRunRecord` 记录。
     */
    @PostMapping("/runs/{id}/cancel")
    public DayEndRunRecord cancel(@PathVariable("id") Long id) {
        return queryService.cancel(id);
    }
}
