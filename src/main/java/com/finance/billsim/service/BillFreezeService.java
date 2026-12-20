package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillFreezeRecord;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.PaymentRecord;
import com.finance.billsim.persistence.mapper.BillFreezeMapper;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.PaymentMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.ParticipantReference;
import com.finance.billsim.protocol.ParticipantRole;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * CIM023 冻结和解除冻结登记处理。
 *
 * <p><b>职责契约：</b>负责校验承兑人渠道或供应链平台发起的司法冻结/解除冻结登记，
 * 原子更新票据冻结标志与风险状态（`RS03`/`RS00`），写入冻结台账并实时向持票人及
 * 未解除质押的质权人下发 `CIM.019.001`（AR09）通知；校验失败时返回失败 `CIM.001.002`。
 * <p><b>结构说明：</b>核心协作者包括 `businessMapper`、`freezeMapper`、`paymentMapper`、
 * `subjectMapper`、`orchestrationService`、`notificationService`、`targetResolver`、
 * `properties` 和 `businessDateProvider`；入口为 `supports` 与 `handle`。
 * <p><b>关键不变量：</b>已结清/已终止或提示付款已同意待清算票据不可冻结；冻结必置
 * `frozen_flag=1` 与 `risk_status=RS03`，解冻仅允许原冻结登记人办理并恢复 `RS00`
 * （非 `RS03` 风险状态原样保留）；供应链平台发起必须使用直接参与者且 `PtcptId=0`。
 */
@Service
public class BillFreezeService implements MessageHandler {
    private static final Set<String> TERMINAL_BILL_STATUSES = new HashSet<String>(
        Arrays.asList("已结清", "已终止", "已撤销", "已作废", "已取消", "已撤票", "已退票")
    );

    private final BusinessMapper businessMapper;
    private final BillFreezeMapper freezeMapper;
    private final PaymentMapper paymentMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final ApprovalOrchestrationService orchestrationService;
    private final CommonNotificationService notificationService;
    private final NotificationTargetResolver targetResolver;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;

    /**
     * 构造冻结/解除冻结登记处理器并注入运行期协作者。
     *
     * <p>实现要点：按依赖倒置原则保存持久化与通知协作者，构造阶段不执行数据库或网络操作。
     *
     * @param businessMapper 票据主档持久化接口。
     * @param freezeMapper 冻结台账持久化接口。
     * @param paymentMapper 付款记录持久化接口，用于检查提示付款是否已同意待清算。
     * @param subjectMapper 业务主体持久化接口，用于识别供应链平台渠道类型。
     * @param orchestrationService 状态迁移与通用确认编排服务。
     * @param notificationService 通用票据信息变更通知服务（CIM.019.001）。
     * @param targetResolver 通知目标解析器，用于定位持票人和质权人渠道。
     * @param properties 模拟器运行配置。
     * @param businessDateProvider 票交所业务日期提供者。
     */
    public BillFreezeService(
        BusinessMapper businessMapper,
        BillFreezeMapper freezeMapper,
        PaymentMapper paymentMapper,
        BusinessSubjectMapper subjectMapper,
        ApprovalOrchestrationService orchestrationService,
        CommonNotificationService notificationService,
        NotificationTargetResolver targetResolver,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider
    ) {
        this.businessMapper = businessMapper;
        this.freezeMapper = freezeMapper;
        this.paymentMapper = paymentMapper;
        this.subjectMapper = subjectMapper;
        this.orchestrationService = orchestrationService;
        this.notificationService = notificationService;
        this.targetResolver = targetResolver;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
    }

    /**
     * 判断当前处理器是否负责指定的 CPES 报文编号。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageCode CPES 报文编号。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    @Override
    public boolean supports(String messageCode) {
        return "CIM.023.001".equals(messageCode);
    }

    /**
     * 处理票据冻结/解冻报文：完成处理器特有的业务校验、状态/关系持久化，并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param originalMessageCode 当前处理的原报文编号。
     *
     * @return 返回处理结果说明。
     */
    @Override
    @Transactional
    public String handle(
        MessageRecord source,
        ParsedXmlMessage request,
        String originalMessageCode
    ) {
        String receiver = isBlank(source.getSenderChannelCode())
            ? properties.getParticipantA().getChannelCode()
            : source.getSenderChannelCode().trim();
        try {
            BillRecord bill = orchestrationService.lockBillByPackageAndSubrange(
                request.getPackageNo(),
                request.getSubrange()
            );
            validate(request, bill);
            ParticipantReference maintainer = request.getParticipant(
                ParticipantRole.MAINTAINER
            );
            String maintainerIdentifier = maintainer.getIdentifier().trim();
            receiver = maintainer.getChannelCode();
            // 若票据存在有效质押关系，读取质权人渠道以便同步下发 AR09 通知。
            String pledgeeChannel = targetResolver.pledgeeChannel(bill.getPackageNo());

            boolean release = "ST02".equals(request.getRegistrationType());
            String action = release ? "RELEASE" : "FREEZE";
            String nextRiskStatus = resolveRiskStatus(bill.getRiskStatus(), release);
            BillFreezeRecord record = new BillFreezeRecord();
            record.setBillId(bill.getId());
            record.setPackageNo(bill.getPackageNo());
            record.setSubrange(request.getSubrange());
            record.setApplicationMessageInstanceId(source.getId());
            record.setMaintainerChannelCode(maintainer.getChannelCode());
            record.setMaintainerParticipantCode(
                orchestrationService.participantCode(maintainer.getChannelCode())
            );
            record.setMaintainerIdentifier(maintainerIdentifier);
            record.setRegistrationType(request.getRegistrationType());
            record.setFreezeAction(action);
            record.setEventDate(request.getFreezeDate());
            record.setRecordStatus(release ? "RECORDED" : "ACTIVE");
            freezeMapper.insert(record);

            orchestrationService.transitionBill(
                source,
                bill,
                null,
                bill.getBillStatus(),
                bill.getCirculationFlag(),
                bill.getTransferabilityMark(),
                bill.getCurrentHolderParticipantCode(),
                bill.getCurrentHolderParticipantIdentifier(),
                bill.getCurrentHolderChannelCode(),
                release ? "BILL_FREEZE_RELEASED" : "BILL_FROZEN",
                "acceptor-freeze"
            );
            int updated = businessMapper.updateBillRestriction(
                bill.getId(),
                release ? 0 : 1,
                bill.getStopPaymentFlag() == null ? 0 : bill.getStopPaymentFlag(),
                nextRiskStatus,
                bill.getVersionNo()
            );
            if (updated != 1) {
                throw new IllegalStateException("票据冻结状态并发更新失败");
            }
            if (release) {
                freezeMapper.markActiveReleased(bill.getId());
            }

            BillRecord refreshed = businessMapper.findBillById(bill.getId());
            BillRecord notificationBill = refreshed == null ? bill : refreshed;
            notificationService.notifyBillChange(
                source,
                notificationBill,
                null,
                "AR09",
                maintainer.getChannelCode(),
                maintainerIdentifier,
                request.getRegistrationType(),
                request.getNotes(),
                null,
                "freeze:" + source.getId(),
                targetResolver.holderAndPledgeeChannels(
                    notificationBill,
                    pledgeeChannel
                ).toArray(new String[0])
            );

            orchestrationService.generateReceiptConfirmationTo(
                source,
                request,
                receiver,
                receiver,
                receiver,
                release ? "解除冻结登记成功" : "冻结登记成功"
            );
            orchestrationService.markProcessed(
                source,
                "COMPLETED",
                release ? "BILL_FREEZE_RELEASED" : "BILL_FROZEN",
                properties.getSuccessCode()
            );
            return release ? "bill freeze released" : "bill frozen";
        } catch (BusinessValidationException exception) {
            orchestrationService.generateFailureConfirmation(
                source,
                request,
                receiver,
                exception.getCode() + ": " + exception.getMessage()
            );
            return "rejected: " + exception.getCode() + ": " + exception.getMessage();
        }
    }

    /**
     * 校验冻结/解除冻结登记的前置条件，不满足时抛出带稳定错误码的业务异常。
     *
     * <p>实现要点：依次校验票据存在性与非终态、业务日期与业务种类/登记类型、承兑人渠道与
     * 供应链平台 `PtcptId=0` 口径、整包金额/区间/标准金额、提示付款已同意待清算拦截，以及
     * 解除冻结登记人与原冻结登记人一致性。
     *
     * <p>失败语义：任一业务规则不满足时抛出 {@link BusinessValidationException} 并阻止写入。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 锁定的票据主档记录。
     */
    private void validate(ParsedXmlMessage request, BillRecord bill) {
        if (bill == null) {
            throw new BusinessValidationException("BILL_NOT_FOUND", "冻结登记票据不存在");
        }
        if (isTerminalBill(bill)) {
            throw new BusinessValidationException(
                "FREEZE_BILL_STATUS_INVALID",
                "票据状态不允许办理冻结或解除冻结登记：" + bill.getBillStatus()
            );
        }
        if (request.getBusinessDate() == null) {
            throw new BusinessValidationException("BUSINESS_DATE_MISSING", "缺少业务申请日期");
        }
        if (!businessDateProvider.currentDate().equals(request.getBusinessDate())) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_NOT_CURRENT",
                "冻结登记申请日期必须为当前票交所业务日期 "
                    + businessDateProvider.currentDate()
            );
        }
        if (!"ME02".equals(bill.getMediaCode())) {
            throw new BusinessValidationException("MEDIA_NOT_CPES", "仅支持 CPES 电票");
        }
        if (!"BC17".equals(request.getBusinessCategory())) {
            throw new BusinessValidationException(
                "FREEZE_BUSINESS_CATEGORY_INVALID",
                "冻结登记业务种类必须为 BC17"
            );
        }
        if (!"ST01".equals(request.getRegistrationType())
            && !"ST02".equals(request.getRegistrationType())) {
            throw new BusinessValidationException(
                "FREEZE_REGISTRATION_TYPE_INVALID",
                "登记类型必须为 ST01 冻结或 ST02 解除冻结"
            );
        }
        if (request.getFreezeDate() == null
            || request.getFreezeDate().isAfter(businessDateProvider.currentDate())) {
            throw new BusinessValidationException(
                "FREEZE_DATE_INVALID",
                "冻结或解除冻结日期不得晚于当前日期"
            );
        }
        ParticipantReference maintainer = request.getParticipant(
            ParticipantRole.MAINTAINER
        );
        validateMaintainer(maintainer, bill);
        if (request.getPackageAmount() == null
            || request.getPackageAmount().compareTo(bill.getFaceAmount()) != 0) {
            throw new BusinessValidationException(
                "FREEZE_AMOUNT_MISMATCH",
                "冻结登记金额必须等于当前持有票据金额"
            );
        }
        String fullRange = bill.getRangeStartNo() == null
            ? "0"
            : String.format(
                "%012d,%012d",
                bill.getRangeStartNo(),
                bill.getRangeEndNo()
            );
        if (request.getSubrange() != null
            && !request.getSubrange().trim().isEmpty()
            && !"0".equals(request.getSubrange().trim())
            && !fullRange.equals(request.getSubrange())) {
            throw new BusinessValidationException(
                "FREEZE_SUBRANGE_MISMATCH",
                "冻结登记目前要求覆盖当前持有的完整子票区间"
            );
        }
        BillAmountRules.validateStandardAmount(request.getStandardAmount());
        boolean release = "ST02".equals(request.getRegistrationType());
        boolean frozen = bill.getFrozenFlag() != null && bill.getFrozenFlag() != 0;
        if (!release) {
            if (frozen) {
                throw new BusinessValidationException("BILL_ALREADY_FROZEN", "票据已冻结");
            }
            PaymentRecord activePayment = paymentMapper.findActivePaymentByBill(bill.getId());
            if (isPromptPaymentClearingInProgress(activePayment)) {
                throw new BusinessValidationException(
                    "FREEZE_PAYMENT_CLEARING_IN_PROGRESS",
                    "提示付款应答同意后、清算结算完成前不能办理冻结登记"
                );
            }
            return;
        }
        BillFreezeRecord activeFreeze = freezeMapper.findLatestActive(bill.getId());
        if (!frozen || activeFreeze == null) {
            throw new BusinessValidationException(
                "BILL_NOT_FROZEN",
                "票据未办理冻结登记或冻结登记已解除"
            );
        }
        if (!sameMaintainer(activeFreeze, maintainer)) {
            throw new BusinessValidationException(
                "FREEZE_RELEASE_MAINTAINER_MISMATCH",
                "解除冻结登记人必须与原冻结登记人为同一人"
            );
        }
    }

    /**
     * 校验维护申请人渠道与供应链平台特殊识别码规则。
     *
     * <p>实现要点：维护申请人必须为承兑人业务办理渠道；供应链平台（`MT05`/`SUPPLY_CHAIN`）
     * 发起冻结/解冻时必须使用直接业务主体信息且 `PtcptId=0`，非供应链平台渠道不得填写 `0`。
     *
     * @param maintainer 报文中的维护申请人信息。
     * @param bill 当前票据主档。
     */
    private void validateMaintainer(ParticipantReference maintainer, BillRecord bill) {
        if (maintainer == null
            || isBlank(maintainer.getChannelCode())
            || !bill.getAcceptorChannelCode().equals(maintainer.getChannelCode())) {
            throw new BusinessValidationException(
                "FREEZE_MAINTAINER_INVALID",
                "冻结登记必须由承兑人业务办理渠道发起"
            );
        }
        if (isBlank(maintainer.getIdentifier())) {
            throw new BusinessValidationException(
                "FREEZE_MAINTAINER_IDENTIFIER_MISSING",
                "冻结/解除冻结登记必须提供维护申请人识别信息"
            );
        }
        String identifier = maintainer.getIdentifier().trim();
        if (isSupplyChainChannel(maintainer.getChannelCode())) {
            if (!maintainer.hasDirectSubjectIdentifier() || !"0".equals(identifier)) {
                throw new BusinessValidationException(
                    "FREEZE_SUPPLY_CHAIN_MAINTAINER_INVALID",
                    "供应链平台发起冻结/解除冻结登记必须使用直接业务主体信息且业务主体识别代码填写 0"
                );
            }
        } else if ("0".equals(identifier)) {
            throw new BusinessValidationException(
                "FREEZE_MAINTAINER_IDENTIFIER_INVALID",
                "非供应链平台渠道发起冻结/解除冻结登记不得将业务主体识别代码填写为 0"
            );
        }
    }

    /**
     * 判断渠道是否属于供应链平台（`MT05`/`SUPPLY_CHAIN`）。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 为供应链平台渠道时返回 `true`。
     */
    private boolean isSupplyChainChannel(String channelCode) {
        BusinessChannelRecord channel = subjectMapper.findChannel(channelCode);
        if (channel == null) {
            return false;
        }
        String type = channel.getChannelType();
        return "MT05".equals(type) || "SUPPLY_CHAIN".equals(type);
    }

    /**
     * 判断票据是否已进入结清、终止或作废等终态。
     *
     * @param bill 票据主档。
     *
     * @return 为终态时返回 `true`。
     */
    private boolean isTerminalBill(BillRecord bill) {
        return Integer.valueOf(1).equals(bill.getSettledFlag())
            || TERMINAL_BILL_STATUSES.contains(bill.getBillStatus())
            || "已结束".equals(bill.getCirculationFlag());
    }

    /**
     * 判断是否存在提示付款已同意应答但尚未完成清算结算的在途付款。
     *
     * @param payment 票据当前在途付款记录。
     *
     * @return 为提示付款已同意/清算排队中时返回 `true`。
     */
    private boolean isPromptPaymentClearingInProgress(PaymentRecord payment) {
        return payment != null
            && "PROMPT".equals(payment.getPaymentType())
            && ("ACCEPTED".equals(payment.getPaymentStatus())
                || "CLEARING_QUEUED".equals(payment.getPaymentStatus()));
    }

    /**
     * 判断解除冻结的登记人与原冻结登记人是否为同一主体。
     *
     * @param activeFreeze 当前生效的冻结台账记录。
     * @param maintainer 本次解冻报文的维护申请人。
     *
     * @return 渠道与识别代码均一致时返回 `true`。
     */
    private boolean sameMaintainer(
        BillFreezeRecord activeFreeze,
        ParticipantReference maintainer
    ) {
        return activeFreeze.getMaintainerChannelCode() != null
            && activeFreeze.getMaintainerChannelCode().equals(maintainer.getChannelCode())
            && activeFreeze.getMaintainerIdentifier() != null
            && activeFreeze.getMaintainerIdentifier().equals(maintainer.getIdentifier().trim());
    }

    /**
     * 计算冻结/解冻后的联动风险状态。
     *
     * <p>实现要点：司法冻结时置为 `RS03`；解除冻结时若当前为 `RS03` 或空则恢复 `RS00`，
     * 若票据带有其他风险状态（如挂失止付/公示催告等）则保留原值。
     *
     * @param currentRiskStatus 票据当前风险状态。
     * @param release 是否为解除冻结。
     *
     * @return 目标风险状态代码。
     */
    private String resolveRiskStatus(String currentRiskStatus, boolean release) {
        if (!release) {
            return "RS03";
        }
        if (isBlank(currentRiskStatus) || "RS03".equals(currentRiskStatus)) {
            return "RS00";
        }
        return currentRiskStatus;
    }

    /**
     * 判断字符串是否为空白。
     *
     * @param value 待判断文本。
     *
     * @return 为 `null` 或全空白时返回 `true`。
     */
    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
