package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BillStateEventRecord;
import com.finance.billsim.domain.DayEndItemResult;
import com.finance.billsim.domain.FileJobRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.DayEndMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 在独立事务中执行单个日终业务对象。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `dayEndMapper`、`businessMapper`、`maturityPromptPaymentService`、`promptPaymentAutoRejectService`、`fileGenerationService`；主要入口包括 `DayEndBusinessExecutor`、`execute`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class DayEndBusinessExecutor {
    private final DayEndMapper dayEndMapper;
    private final BusinessMapper businessMapper;
    private final MaturityPromptPaymentService maturityPromptPaymentService;
    private final PromptPaymentAutoRejectService promptPaymentAutoRejectService;
    private final PendingBusinessExpiryService pendingBusinessExpiryService;
    private final CommonNotificationService notificationService;
    private final NotificationTargetResolver targetResolver;
    private final FileGenerationService fileGenerationService;
    private final BusinessDateService businessDateService;
    private final BusinessDateSwitchService businessDateSwitchService;
    private final DiscountMaturityService discountMaturityService;
    private final TradeRepoMaturityService tradeRepoMaturityService;
    private final TradeDayEndExpiryService tradeDayEndExpiryService;
    private final Clock clock;

    /**
     * 构造 `DayEndBusinessExecutor` 并保存运行期协作者。
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param dayEndMapper dayend持久化接口，用于读取或写入相关表。
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param maturityPromptPaymentService 到期自动提示付款业务组件，用于生成到期提示付款申请。
     * @param promptPaymentAutoRejectService 提示付款日终自动拒付服务。
     * @param pendingBusinessExpiryService 未应答业务清退和 NT06/NT07 通知服务。
     * @param notificationService 统一 CIM.018/CIM.019 通知服务，用于 AR01/AR03。
     * @param targetResolver 通知目标解析器，按票据关系定位保证人、持票人和质权人。
     * @param fileGenerationService filegeneration业务组件，用于完成对应的校验、编排或持久化。
     * @param businessDateService 票交所业务日期服务。
     * @param businessDateSwitchService 切日状态机。
     * @param discountMaturityService 回购式贴现逾期未赎回状态恢复服务。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public DayEndBusinessExecutor(
        DayEndMapper dayEndMapper,
        BusinessMapper businessMapper,
        MaturityPromptPaymentService maturityPromptPaymentService,
        PromptPaymentAutoRejectService promptPaymentAutoRejectService,
        PendingBusinessExpiryService pendingBusinessExpiryService,
        CommonNotificationService notificationService,
        NotificationTargetResolver targetResolver,
        FileGenerationService fileGenerationService,
        BusinessDateService businessDateService,
        BusinessDateSwitchService businessDateSwitchService,
        DiscountMaturityService discountMaturityService,
        TradeRepoMaturityService tradeRepoMaturityService,
        TradeDayEndExpiryService tradeDayEndExpiryService,
        Clock clock
    ) {
        this.dayEndMapper = dayEndMapper;
        this.businessMapper = businessMapper;
        this.maturityPromptPaymentService = maturityPromptPaymentService;
        this.promptPaymentAutoRejectService = promptPaymentAutoRejectService;
        this.pendingBusinessExpiryService = pendingBusinessExpiryService;
        this.notificationService = notificationService;
        this.targetResolver = targetResolver;
        this.fileGenerationService = fileGenerationService;
        this.businessDateService = businessDateService;
        this.businessDateSwitchService = businessDateSwitchService;
        this.discountMaturityService = discountMaturityService;
        this.tradeRepoMaturityService = tradeRepoMaturityService;
        this.tradeDayEndExpiryService = tradeDayEndExpiryService;
        this.clock = clock;
    }

    /**
     * 按业务不变量处理`execute`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param jobCode job代码对象，类型为 `DayEndJobCode`，作为“execute”处理的输入。
     * @param businessKey 业务key字符串值，具体格式由对应协议字段约束。
     * @param businessDate 业务日期业务日期。
     * @param runId run业务标识。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public DayEndItemResult execute(
        DayEndJobCode jobCode,
        String businessKey,
        LocalDate businessDate,
        Long runId
    ) {
        if (jobCode == DayEndJobCode.BILL_DUE_TRANSITION) {
            if (businessKey != null && businessKey.startsWith("repo-discount:")) {
                Long discountId = numericKey(businessKey, "repo-discount:");
                return discountMaturityService.processOverdueRepoDiscount(
                    discountId,
                    businessDate,
                    String.valueOf(runId)
                );
            }
            if (businessKey != null && businessKey.startsWith("repo-deal:")) {
                String dealId = businessKey.substring("repo-deal:".length());
                return tradeRepoMaturityService.processMatureRepoDeal(
                    dealId,
                    businessDate,
                    String.valueOf(runId)
                );
            }
            return processMaturityBill(businessKey, businessDate, runId);
        }
        if (jobCode == DayEndJobCode.PROMPT_PAYMENT_BATCH) {
            return processPromptPayment(businessKey, businessDate);
        }
        if (jobCode == DayEndJobCode.PROMPT_PAYMENT_AUTO_REJECT) {
            return processPromptPaymentAutoReject(businessKey, businessDate);
        }
        if (jobCode == DayEndJobCode.PENDING_BUSINESS_EXPIRY) {
            if (businessKey != null && businessKey.startsWith("trade-quote:")) {
                return tradeDayEndExpiryService.expireDialogueQuote(
                    businessKey.substring("trade-quote:".length()),
                    businessDate
                );
            }
            if (businessKey != null && businessKey.startsWith("trade-click:")) {
                return tradeDayEndExpiryService.expireClickQuote(
                    businessKey.substring("trade-click:".length()),
                    businessDate
                );
            }
            if (businessKey != null && businessKey.startsWith("trade-anon:")) {
                return tradeDayEndExpiryService.expireAnonymousQuote(
                    businessKey.substring("trade-anon:".length()),
                    businessDate
                );
            }
            if (businessKey != null && businessKey.startsWith("trade-inquiry:")) {
                return tradeDayEndExpiryService.expireInquiry(
                    businessKey.substring("trade-inquiry:".length()),
                    businessDate
                );
            }
            if (businessKey != null && businessKey.startsWith("rediscount-apply:")) {
                return tradeDayEndExpiryService.expireRediscountApply(
                    businessKey.substring("rediscount-apply:".length()),
                    businessDate
                );
            }
            return processPendingBusinessExpiry(businessKey, businessDate);
        }
        if (jobCode == DayEndJobCode.CLEARING_UNRESOLVED) {
            return processUnresolvedClearing(businessKey);
        }
        if (jobCode == DayEndJobCode.DAY_END_FILE_GENERATION) {
            return processFileGeneration(businessDate, runId);
        }
        if (jobCode == DayEndJobCode.BUSINESS_DATE_SWITCH) {
            return processBusinessDateSwitch(businessKey, businessDate, runId);
        }
        throw new BusinessValidationException(
            "DAY_END_JOB_UNSUPPORTED",
            "未实现的日终任务：" + jobCode
        );
    }

    /**
     * 执行切日任务：校验当前业务日期，推进到下一个营业日并下发营业日调整通知。
     *
     * <p>实现要点：切日目标固定为运行业务日期的下一个营业日；如果当前业务日期已经推进到目标日，
     * 返回 skipped 以支持日终明细重试；如果当前业务日期已经越过目标日，拒绝回退。
     *
     * @param businessKey 切日业务键，格式为 `business-date:yyyy-MM-dd`。
     * @param businessDate 日终运行所属业务日期，也是切日前的业务日期。
     * @param runId 日终运行号，写入切日历史和操作人标识。
     *
     * @return 返回切日结果。
     */
    private DayEndItemResult processBusinessDateSwitch(
        String businessKey,
        LocalDate businessDate,
        Long runId
    ) {
        String expectedKey = "business-date:" + businessDate;
        if (!expectedKey.equals(businessKey)) {
            throw new BusinessValidationException(
                "DAY_END_SWITCH_KEY_INVALID",
                "切日任务业务键格式错误：" + businessKey
            );
        }
        LocalDate current = businessDateService.currentDate();
        LocalDate target = businessDateService.nextBusinessDate(businessDate);
        if (current.equals(target)) {
            return DayEndItemResult.skipped(
                "BUSINESS_DATE_ALREADY_SWITCHED",
                "业务日期已切换至 " + target + "，无需重复切日"
            );
        }
        if (!current.equals(businessDate)) {
            throw new BusinessValidationException(
                "DAY_END_SWITCH_DATE_MISMATCH",
                "当前业务日期 " + current + " 与日终运行日期 " + businessDate
                    + " 不一致，不能执行该切日任务"
            );
        }
        BusinessDateSwitchResult result = businessDateSwitchService.switchTo(
            target,
            "DAY_END",
            "day-end:" + runId,
            "日终运行 #" + runId + " 切日",
            runId
        );
        return DayEndItemResult.succeeded(
            "BUSINESS_DATE_SWITCHED",
            "业务日期已从 " + result.getFromDate() + " 切换至 " + result.getToDate()
                + "，营业日调整通知 " + result.getNotificationCount() + " 条"
                + (result.getSkippedChannelCount() > 0
                    ? "，跳过未配置外部渠道 " + result.getSkippedChannelCount() + " 个"
                    : ""),
            null
        );
    }

    /**
     * 执行`FileGeneration`的完整业务步骤，协调业务记录、票据状态和应答；任一步失败都会终止当前处理。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param businessDate 业务日期业务日期。
     * @param runId run业务标识。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    private DayEndItemResult processFileGeneration(
        LocalDate businessDate,
        Long runId
    ) {
        Map<String, Object> result = fileGenerationService.generateDayEndSet(businessDate, runId);
        List<?> files = (List<?>) result.get("files");
        List<?> errors = (List<?>) result.get("errors");
        FileJobRecord marker = (FileJobRecord) result.get("completionMarker");
        if (errors != null && !errors.isEmpty()) {
            return DayEndItemResult.failed(
                "DAY_END_FILE_GENERATION_PARTIAL",
                "文件生成存在 " + errors.size() + " 类失败，完成标记未生成："
                    + errors
            );
        }
        if (marker == null) {
            return DayEndItemResult.failed(
                "DAY_END_COMPLETION_MARKER_MISSING",
                "六类必备文件已处理，但完成标记未生成"
            );
        }
        int fileCount = files == null ? 0 : files.size();
        return DayEndItemResult.succeeded(
            "DAY_END_FILES_READY",
            "已生成 " + fileCount + " 类文件，完成标记 #" + marker.getId(),
            null
        );
    }

    /**
     * 执行到期/逾期合并任务的完整业务步骤，协调票据状态、逾期标志和状态事件。
     *
     * <p>实现要点：到期日为业务日期次日且仍处于已出票/已承兑待收票的票据，执行 T-1 自动作废并
     * 生成 AR01；到期日早于或等于当前业务日期的未结清票据，一次性写入「已到期」和逾期标志并生成
     * AR03。补跑历史票据时也在同一事务内完成，避免同日重复；逾期日期取票据自身的到期日，重复运行
     * 通过 `overdue_flag` 幂等跳过。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param businessDate 业务日期业务日期。
     * @param runId run业务标识。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    private DayEndItemResult processMaturityBill(
        String packageNo,
        LocalDate businessDate,
        Long runId
    ) {
        BillRecord bill = lockBill(packageNo);
        if (bill.getDueDate() == null) {
            return DayEndItemResult.skipped("BILL_DUE_DATE_MISSING", "票据缺少到期日");
        }
        // 票面到期日 T-1 日终：出票已登记、提示承兑/收票待签收、保证待签收票据自动作废。
        if (bill.getDueDate().isAfter(businessDate)) {
            return processBillVoidBeforeDue(bill, businessDate, runId);
        }
        if (Integer.valueOf(1).equals(bill.getOverdueFlag())) {
            return DayEndItemResult.skipped("BILL_ALREADY_OVERDUE", "票据已标记逾期");
        }
        if (!eligibleForMaturityTransition(bill)) {
            return DayEndItemResult.skipped(
                "BILL_MATURITY_STATE_UNCHANGED",
                "票据状态或限制不允许到期/逾期推进"
            );
        }
        String previousStatus = bill.getBillStatus();
        int updated = dayEndMapper.markBillMaturedAndOverdue(
            bill.getId(),
            bill.getVersionNo()
        );
        requireSingleUpdate(updated, "BILL_MATURITY_CONCURRENT_UPDATE");
        boolean statusAdvanced = !"已到期".equals(previousStatus);
        if (statusAdvanced) {
            insertBillEvent(
                bill,
                "BILL_DUE",
                previousStatus,
                "已到期",
                bill.getCirculationFlag(),
                bill.getCirculationFlag(),
                "day-end:" + runId + ":BILL_DUE"
            );
        }
        insertBillEvent(
            bill,
            "BILL_OVERDUE",
            "已到期",
            "已到期",
            bill.getCirculationFlag(),
            bill.getCirculationFlag(),
            "day-end:" + runId + ":BILL_OVERDUE"
        );
        BillRecord refreshed = businessMapper.findBillById(bill.getId());
        notificationService.notifyBillChange(
            null,
            refreshed,
            null,
            "AR03",
            refreshed.getDrawerChannelCode(),
            refreshed.getDrawerParticipantIdentifier(),
            null,
            null,
            "票据已逾票据业务办理时限，限制相关业务办理",
            businessDate,
            "bill-overdue:" + bill.getId(),
            targetResolver.overdueChannels(refreshed).toArray(new String[0])
        );
        String message = statusAdvanced
            ? "票据已推进为已到期并标记逾期，到期日 " + bill.getDueDate()
                + "，业务日期 " + businessDate
            : "票据已标记逾期，到期日 " + bill.getDueDate()
                + "，业务日期 " + businessDate;
        return DayEndItemResult.succeeded(
            statusAdvanced ? "BILL_MARKED_DUE_AND_OVERDUE" : "BILL_MARKED_OVERDUE",
            message,
            null
        );
    }

    /**
     * 执行票面到期日 T-1 日终自动作废，并生成 CIM.019/AR01 通知。
     *
     * <p>实现要点：仅作废仍处于待签收链路的已出票/已承兑票据（流通标志为待收票），
     * 已收票、冻结、止付、结清和终态票据不处理；作废后通知出票人、出票保证人、承兑人、
     * 承兑保证人和收款人。
     *
     * @param bill 到期日为业务日期次日的票据。
     * @param businessDate 日终业务日期。
     * @param runId 日终运行号。
     *
     * @return 返回作废结果。
     */
    private DayEndItemResult processBillVoidBeforeDue(
        BillRecord bill,
        LocalDate businessDate,
        Long runId
    ) {
        LocalDate nextBusinessDate = businessDateService.nextBusinessDate(businessDate);
        if (!bill.getDueDate().isAfter(businessDate)
            || bill.getDueDate().isAfter(nextBusinessDate)) {
            return DayEndItemResult.skipped("BILL_NOT_DUE_TOMORROW", "票据不是到期日前一营业日");
        }
        if (!("已出票".equals(bill.getBillStatus())
            || "已承兑".equals(bill.getBillStatus()))
            || !"待收票".equals(bill.getCirculationFlag())) {
            return DayEndItemResult.skipped(
                "BILL_VOID_STATE_UNCHANGED",
                "票据状态或流通标志不允许到期前作废"
            );
        }
        if (isTrue(bill.getSettledFlag())
            || isTrue(bill.getFrozenFlag())
            || isTrue(bill.getStopPaymentFlag())) {
            return DayEndItemResult.skipped(
                "BILL_VOID_RESTRICTED",
                "票据已结清、冻结或止付，不允许到期前作废"
            );
        }
        String previousStatus = bill.getBillStatus();
        String previousFlag = bill.getCirculationFlag();
        int updated = businessMapper.updateBillState(
            bill.getId(),
            "已终止",
            "已结束",
            bill.getTransferabilityMark(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderChannelCode(),
            bill.getVersionNo()
        );
        requireSingleUpdate(updated, "BILL_VOID_CONCURRENT_UPDATE");
        insertBillEvent(
            bill,
            "BILL_VOIDED_BEFORE_DUE",
            previousStatus,
            "已终止",
            previousFlag,
            "已结束",
            "day-end:" + runId + ":BILL_VOID"
        );
        BillRecord refreshed = businessMapper.findBillById(bill.getId());
        notificationService.notifyBillChange(
            null,
            refreshed,
            null,
            "AR01",
            refreshed.getDrawerChannelCode(),
            refreshed.getDrawerParticipantIdentifier(),
            null,
            null,
            "票面到期日前一日日终自动作废",
            businessDate,
            "bill-void:" + bill.getId(),
            targetResolver.billPartyChannels(refreshed).toArray(new String[0])
        );
        return DayEndItemResult.succeeded(
            "BILL_VOIDED_BEFORE_DUE",
            "票据已在到期日前一日作废，到期日 " + bill.getDueDate(),
            null
        );
    }

    /**
     * 对申请日日终仍未应答的提示付款执行自动拒付。
     *
     * <p>实现要点：解析候选中的付款记录主键，调用自动拒付服务恢复票据并发送 NT05；
     * 已处理记录返回 skipped，重复日终运行不重复拒付。
     *
     * @param businessKey 业务key字符串值，格式为 `prompt-payment:{id}`。
     * @param businessDate 日终业务日期，用于恢复票据状态和生成通知 `Dt`。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    private DayEndItemResult processPromptPaymentAutoReject(
        String businessKey,
        LocalDate businessDate
    ) {
        Long paymentId = numericKey(businessKey, "prompt-payment:");
        String result = promptPaymentAutoRejectService.reject(paymentId, businessDate);
        if (result != null && result.startsWith("skipped")) {
            return DayEndItemResult.skipped(
                "PROMPT_PAYMENT_AUTO_REJECT_SKIPPED",
                result
            );
        }
        return DayEndItemResult.succeeded(
            "PROMPT_PAYMENT_AUTO_REJECTED",
            result,
            null
        );
    }

    /**
     * 清退一条未应答业务案例。
     *
     * <p>实现要点：解析业务案例主键并调用清退服务，服务在同一事务内恢复票据、更新关系并生成
     * NT06/NT07；不可清退的案例返回 skipped，重复日终运行不重复清退。
     *
     * @param businessKey 业务键，格式为 `business-case:{id}`。
     * @param businessDate 日终业务日期，用于区分 NT06/NT07 并写入通知日期。
     * @return 返回清退结果。
     */
    private DayEndItemResult processPendingBusinessExpiry(
        String businessKey,
        LocalDate businessDate
    ) {
        Long businessCaseId = numericKey(businessKey, "business-case:");
        String result = pendingBusinessExpiryService.expire(businessCaseId, businessDate);
        if (result != null && result.startsWith("PENDING_BUSINESS_NOT_APPLICABLE")) {
            return DayEndItemResult.skipped("PENDING_BUSINESS_EXPIRY_SKIPPED", result);
        }
        return DayEndItemResult.succeeded(
            "PENDING_BUSINESS_EXPIRED",
            result,
            null
        );
    }

    /**
     * 执行提示付款的完整业务步骤，协调业务记录、票据状态和应答；任一步失败都会终止当前处理。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param businessDate 业务日期业务日期。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    private DayEndItemResult processPromptPayment(String packageNo, LocalDate businessDate) {
        String result = maturityPromptPaymentService.processBill(packageNo, businessDate);
        if (result.startsWith("skipped")) {
            return DayEndItemResult.skipped("MATURITY_PROMPT_SKIPPED", result);
        }
        return DayEndItemResult.succeeded(
            "MATURITY_PROMPT_PROCESSED",
            result,
            null
        );
    }

    /**
     * 执行`UnresolvedClearing`的完整业务步骤，协调业务记录、票据状态和应答；任一步失败都会终止当前处理。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param businessKey 业务key字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回本次处理的统一结果，包含业务状态和说明。
     */
    private DayEndItemResult processUnresolvedClearing(String businessKey) {
        Long clearingId = numericKey(businessKey, "clearing:");
        return DayEndItemResult.succeeded(
            "MANUAL_CLEARING_REVIEW_REQUIRED",
            "清算请求 " + clearingId + " 仍处于排队状态，已生成人工复核明细",
            null
        );
    }

    /**
     * 按业务不变量处理`lockBill`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param packageNo 30 位 CPES 票据包号。
     *
     * @return 返回读取、创建或更新后的 `BillRecord` 记录。
     */
    private BillRecord lockBill(String packageNo) {
        BillRecord bill = businessMapper.findBillForUpdate(packageNo);
        if (bill == null) {
            throw new BusinessValidationException(
                "DAY_END_BILL_NOT_FOUND",
                "日终票据不存在：" + packageNo
            );
        }
        return bill;
    }

    /**
     * 判断票据是否允许进入到期/逾期合并推进。
     *
     * <p>实现要点：已结清、冻结、止付、处理中以及终态票据都不参与推进；
     * 已到期但未逾期的票据仍允许进入，以便在到期日当日日终追加逾期标记。
     *
     * @param bill 票据对象，类型为 `BillRecord`。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    private boolean eligibleForMaturityTransition(BillRecord bill) {
        return !isTrue(bill.getSettledFlag())
            && !isTrue(bill.getFrozenFlag())
            && !isTrue(bill.getStopPaymentFlag())
            && !"处理中".equals(bill.getCirculationFlag())
            && !isTerminal(bill.getBillStatus());
    }

    /**
     * 判断`isTerminal`条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param status 需要写入或查询的业务状态。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    private boolean isTerminal(String status) {
        return "已结清".equals(status)
            || "已结束".equals(status)
            || "已终止".equals(status)
            || "已取消".equals(status)
            || "已撤销".equals(status)
            || "已作废".equals(status)
            || "已拒付".equals(status);
    }

    /**
     * 新增票据事件记录，并补齐主键、时间或状态等持久化字段。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联。
     *
     * @param bill 票据对象，类型为 `BillRecord`，作为“insertBillEvent”处理的输入。
     * @param eventType 票据状态事件类型。
     * @param oldStatus 票据更新前的业务状态。
     * @param newStatus 票据更新后的业务状态。
     * @param oldFlag 票据更新前的流通标志。
     * @param newFlag 票据更新后的流通标志。
     * @param operatorId operator业务标识。
     */
    private void insertBillEvent(
        BillRecord bill,
        String eventType,
        String oldStatus,
        String newStatus,
        String oldFlag,
        String newFlag,
        String operatorId
    ) {
        BillStateEventRecord event = new BillStateEventRecord();
        event.setBillId(bill.getId());
        event.setBusinessCaseId(null);
        event.setTriggerMessageInstanceId(null);
        event.setEventType(eventType);
        event.setOldBillStatus(oldStatus);
        event.setNewBillStatus(newStatus);
        event.setOldCirculationFlag(oldFlag);
        event.setNewCirculationFlag(newFlag);
        event.setOldHolderParticipantCode(bill.getCurrentHolderParticipantCode());
        event.setNewHolderParticipantCode(bill.getCurrentHolderParticipantCode());
        event.setEventTime(LocalDateTime.now(clock));
        event.setOperatorType("SYSTEM");
        event.setOperatorId(operatorId);
        businessMapper.insertBillStateEvent(event);
    }

    /**
     * 校验`SingleUpdate`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param updated 更新后数值，用于方法中的计数、序号或状态判断。
     * @param errorCode error代码字符串值，具体格式由对应协议字段约束。
     */
    private void requireSingleUpdate(int updated, String errorCode) {
        if (updated != 1) {
            throw new BusinessValidationException(errorCode, "日终状态更新发生并发冲突");
        }
    }

    /**
     * 按业务不变量处理`numericKey`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param businessKey 业务key字符串值，具体格式由对应协议字段约束。
     * @param prefix prefix字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    private Long numericKey(String businessKey, String prefix) {
        if (businessKey == null || !businessKey.startsWith(prefix)) {
            throw new BusinessValidationException(
                "DAY_END_BUSINESS_KEY_INVALID",
                "日终业务键格式错误：" + businessKey
            );
        }
        try {
            long value = Long.parseLong(businessKey.substring(prefix.length()));
            if (value <= 0) {
                throw new NumberFormatException("not positive");
            }
            return value;
        } catch (NumberFormatException exception) {
            throw new BusinessValidationException(
                "DAY_END_BUSINESS_KEY_INVALID",
                "日终业务键格式错误：" + businessKey
            );
        }
    }

    /**
     * 判断`isTrue`条件并返回布尔结论，不修改任何业务状态。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param value 待规范化、拼接或编码的输入值。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    private boolean isTrue(Integer value) {
        return value != null && value != 0;
    }
}
