package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BillStateEventRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.Cim025Detail;
import com.finance.billsim.domain.EndorsementRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.ProtocolException;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 背书转让申请、签收和权属变更。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `businessMapper`、`messageMapper`、`messageRecorder`、`messageIdService`、`headerFactory`、`xmlWriter`、`outboxService`、`packageNumberValidator`；主要入口包括 `EndorsementService`、`process`、`supports`、`handle`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class EndorsementService implements MessageHandler {
    private final BusinessMapper businessMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final BillSplitService billSplitService;
    private final MessageMapper messageMapper;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final SimulatorXmlWriter xmlWriter;
    private final OutboxService outboxService;
    private final PackageNumberValidator packageNumberValidator;
    private final ApprovalValidationService validationService;
    private final ApprovalPolicyService approvalPolicyService;
    private final ApprovalOrchestrationService orchestrationService;
    private final Cim025Assembler cim025Assembler;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造 `EndorsementService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、报文持久化接口，用于读取或写入相关表、留痕组件，用于保存报文、状态或协议失败现场、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、XML 报文体生成组件，按 XSD 顺序构造字段、待发送箱业务组件，用于完成对应的校验、编排或持久化、协议字段校验组件、审批policy业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“EndorsementService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param subjectMapper 业务主体持久化接口，用于校验背书双方是否为企业。
     * @param billSplitService 票据拆包服务，用于部分背书拆出低序号业务包。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param messageRecorder 留痕组件，用于保存报文、状态或协议失败现场。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param xmlWriter XML 报文体生成组件，按 XSD 顺序构造字段。
     * @param outboxService 待发送箱业务组件，用于完成对应的校验、编排或持久化。
     * @param packageNumberValidator 协议字段校验组件。
     * @param approvalPolicyService 审批policy业务组件，用于完成对应的校验、编排或持久化。
     * @param orchestrationService 审批编排组件，用于解析实际票据系统渠道和统一回执路由。
     * @param cim025Assembler 票据详情参与方和历史行为组装器。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“EndorsementService”处理的输入。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public EndorsementService(
        BusinessMapper businessMapper,
        BusinessSubjectMapper subjectMapper,
        BillSplitService billSplitService,
        MessageMapper messageMapper,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        SimulatorXmlWriter xmlWriter,
        OutboxService outboxService,
        PackageNumberValidator packageNumberValidator,
        ApprovalValidationService validationService,
        ApprovalPolicyService approvalPolicyService,
        ApprovalOrchestrationService orchestrationService,
        Cim025Assembler cim025Assembler,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.subjectMapper = subjectMapper;
        this.billSplitService = billSplitService;
        this.messageMapper = messageMapper;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.xmlWriter = xmlWriter;
        this.outboxService = outboxService;
        this.packageNumberValidator = packageNumberValidator;
        this.validationService = validationService;
        this.approvalPolicyService = approvalPolicyService;
        this.orchestrationService = orchestrationService;
        this.cim025Assembler = cim025Assembler;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
        this.clock = clock;
    }

    /**
     * 执行`process`的完整业务步骤，协调业务记录、票据状态和应答；任一步失败都会终止当前处理。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；使用行锁或锁定查询取得当前业务记录，为并发状态变更建立一致性基础；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param originalMessageCode 当前处理的原报文编号。
     *
     * @return 返回处理结果说明。
     */
    @Transactional
    public String process(
        MessageRecord source,
        ParsedXmlMessage request,
        String originalMessageCode
    ) {
        try {
            BillRecord bill = lockEndorsementBill(request);
            validate(request, bill);

            boolean sameParticipant = sameParticipant(request, bill);

            BusinessCaseRecord businessCase = createBusinessCase(source, request, sameParticipant);
            source.setBusinessCaseId(businessCase.getId());
            messageMapper.markProcessed(
                source.getId(),
                sameParticipant ? "APPLICATION_ACCEPTED" : "COMPLETED",
                "ENDORSEMENT_APPLIED",
                properties.getSuccessCode(),
                businessCase.getId()
            );

            generateApplicationConfirmation(source, request);
            BillRecord businessBill = billSplitService.splitForBusiness(
                bill,
                request.getSubrange(),
                request.getPackageAmount(),
                businessCase.getId()
            );
            EndorsementRecord endorsement = createEndorsement(
                source,
                request,
                businessBill,
                businessCase.getId()
            );
            applyApplicationState(source, request, businessBill, businessCase, endorsement);
            generateForwardAndDetail(source, request, businessBill, businessCase);

            ApprovalDecision decision = approvalPolicyService.plan(
                source,
                request,
                "ENDORSEMENT",
                businessCase,
                request.getEndorseeChannelCode(),
                sameParticipant
            );
            if ("EXTERNAL_WAIT".equals(decision.getReason())) {
                businessMapper.updateBusinessCaseStatus(
                    businessCase.getId(),
                    "WAIT_EXTERNAL_RESPONSE",
                    "WAIT_EXTERNAL_ENDORSEMENT"
                );
                messageMapper.markProcessed(
                    source.getId(),
                    "APPLICATION_ACCEPTED",
                    "ENDORSEMENT_FORWARDED_EXTERNAL",
                    properties.getSuccessCode(),
                    businessCase.getId()
                );
                return "forwarded to external participant";
            }
            if (!decision.isImmediate()) {
                businessMapper.updateBusinessCaseStatus(
                    businessCase.getId(),
                    "ACCEPTANCE_PENDING",
                    "WAIT_SAME_PARTICIPANT_SIGNATURE"
                );
                return sameParticipant
                    ? "same participant: forwarded back to participant A"
                    : "approval waiting: " + decision.getReason();
            }

            return performVirtualAcceptance(
                source,
                request,
                businessBill,
                businessCase,
                endorsement,
                decision.isAccepted()
            );
        } catch (BusinessValidationException exception) {
            generateFailureConfirmation(source, request, exception.getCode() + ": " + exception.getMessage());
            return "rejected: " + exception.getMessage();
        }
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
        return "NES.006.001".equals(messageCode);
    }

    /**
     * 处理背书报文：完成处理器特有的业务校验、状态/关系持久化，并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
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
        return process(source, request, originalMessageCode);
    }

    /**
     * 锁定本次背书对应的票据。
     *
     * <p>普通背书按报文子票区间起点锁定；批量背书只填写子票区间尾号时，
     * 先按尾号定位持票人名下的票据（包），再根据票据金额换算出本次实际子票区间。
     *
     * @param request 背书申请。
     * @return 返回锁定后的票据。
     */
    private BillRecord lockEndorsementBill(ParsedXmlMessage request) {
        String tail = trim(request.getExtensions().get("CdRangeEnd"));
        boolean hasSubrange = request.getSubrange() != null
            && !request.getSubrange().trim().isEmpty();
        if (tail != null && hasSubrange) {
            throw new BusinessValidationException(
                "ENDORSEMENT_RANGE_AND_TAIL_CONFLICT",
                "普通背书填写子票区间，批量背书只填写子票区间尾号，二者不能同时出现"
            );
        }
        if (tail == null) {
            return businessMapper.findBillForUpdateByHolder(
                request.getPackageNo(),
                request.getEndorserChannelCode(),
                request.getEndorserParticipantIdentifier(),
                rangeStart(request.getSubrange())
            );
        }
        long tailNo;
        try {
            tailNo = Long.parseLong(tail);
        } catch (NumberFormatException exception) {
            throw new BusinessValidationException(
                "ENDORSEMENT_TAIL_INVALID",
                "子票区间尾号必须为数字"
            );
        }
        BillRecord bill = businessMapper.findBillForUpdateByHolderAndTail(
            request.getPackageNo(),
            request.getEndorserChannelCode(),
            request.getEndorserParticipantIdentifier(),
            tailNo
        );
        if (bill == null) {
            throw new BusinessValidationException(
                "ENDORSEMENT_TAIL_NOT_FOUND",
                "无法找到指定尾号的（子）票据包"
            );
        }
        if (bill.getRangeStartNo() == null || bill.getRangeEndNo() == null) {
            throw new BusinessValidationException(
                "ENDORSEMENT_TAIL_INVALID",
                "不可分包票据不能使用批量背书"
            );
        }
        BigDecimal standard = request.getStandardAmount() == null
            ? bill.getStandardAmount()
            : request.getStandardAmount();
        BigDecimal amount = request.getPackageAmount();
        if (standard == null || standard.signum() <= 0 || amount == null) {
            throw new BusinessValidationException(
                "ENDORSEMENT_TAIL_INVALID",
                "批量背书必须填写票据金额和标准金额"
            );
        }
        long units;
        try {
            units = amount.divide(
                standard,
                0,
                java.math.RoundingMode.UNNECESSARY
            ).longValueExact();
        } catch (ArithmeticException exception) {
            throw new BusinessValidationException(
                "AMOUNT_NOT_STANDARD_MULTIPLE",
                "背书金额不是标准金额整数倍"
            );
        }
        long end = bill.getRangeStartNo() + units - 1;
        if (units <= 0 || end > bill.getRangeEndNo()) {
            throw new BusinessValidationException(
                "ENDORSEMENT_TAIL_AMOUNT_EXCEEDED",
                "批量背书金额超出尾号所在票据（包）的持有区间"
            );
        }
        request.setSubrange(String.format(
            "%012d,%012d",
            bill.getRangeStartNo(),
            end
        ));
        return bill;
    }

    /**
     * 去掉首尾空白，空字符串归一化为 null。
     *
     * @param value 输入值。
     * @return 返回规范化后的字符串。
     */
    private String trim(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * 校验`validate`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“validate”处理的输入。
     */
    private void validate(ParsedXmlMessage request, BillRecord bill) {
        packageNumberValidator.validate(
            request.getPackageNo(),
            bill == null ? null : bill.getBillType()
        );
        if (request.getBusinessCategory() == null || !"BC07".equals(request.getBusinessCategory())) {
            throw new BusinessValidationException("BUSINESS_CATEGORY_INVALID", "业务种类不是背书转让申请");
        }
        validationService.validateOrderInformation(request);
        if (request.getBusinessDate() == null) {
            throw new BusinessValidationException("BUSINESS_DATE_MISSING", "缺少业务申请日期");
        }
        if (!businessDateProvider.currentDate().equals(request.getBusinessDate())) {
            throw new BusinessValidationException(
                "BUSINESS_DATE_NOT_CURRENT",
                "背书申请日期必须为当前票交所业务日期 "
                    + businessDateProvider.currentDate()
            );
        }
        if (bill == null) {
            throw new BusinessValidationException("BILL_NOT_FOUND", "票据包不存在");
        }
        if (!"ME02".equals(bill.getMediaCode())) {
            throw new BusinessValidationException("MEDIA_NOT_CPES", "仅支持 CPES 电票");
        }
        if ("EM01".equals(bill.getTransferabilityMark())) {
            throw new BusinessValidationException(
                "BILL_NOT_TRANSFERABLE",
                "票据已标记不得转让，不得背书转让"
            );
        }
        if (request.getBusinessDate().isAfter(bill.getDueDate()) ||
            request.getBusinessDate().isEqual(bill.getDueDate())) {
            throw new BusinessValidationException("ENDORSEMENT_AFTER_DUE", "背书申请日期必须早于票面到期日");
        }
        if (!"已收票".equals(bill.getBillStatus())) {
            throw new BusinessValidationException("BILL_STATUS_INVALID", "票据当前状态不允许背书：" + bill.getBillStatus());
        }
        if (!"可流通".equals(bill.getCirculationFlag())) {
            throw new BusinessValidationException("CIRCULATION_FLAG_INVALID", "票据流通标志不允许背书：" + bill.getCirculationFlag());
        }
        if (isTrue(bill.getFrozenFlag())) {
            throw new BusinessValidationException("BILL_FROZEN", "票据已冻结");
        }
        if (isTrue(bill.getStopPaymentFlag())) {
            throw new BusinessValidationException("BILL_STOPPED", "票据已止付");
        }
        if (bill.getRiskStatus() != null && !"RS00".equals(bill.getRiskStatus())) {
            throw new BusinessValidationException("BILL_RISK_RESTRICTED", "风险票据不能发起背书：" + bill.getRiskStatus());
        }
        if (!bill.getCurrentHolderChannelCode().equals(request.getEndorserChannelCode())
            || !bill.getCurrentHolderParticipantIdentifier()
                .equals(request.getEndorserParticipantIdentifier())) {
            throw new BusinessValidationException(
                "ENDORSER_NOT_HOLDER",
                "背书申请人不是票据当前持票人"
            );
        }
        if (request.getEndorseeChannelCode() == null || request.getEndorseeParticipantIdentifier() == null) {
            throw new BusinessValidationException("ENDORSEE_MISSING", "缺少被背书人信息");
        }
        com.finance.billsim.domain.EnterpriseCustomerRecord endorserEnterprise = requireEnterprise(
            request.getEndorserChannelCode(),
            request.getEndorserParticipantIdentifier(),
            "背书人"
        );
        com.finance.billsim.domain.EnterpriseCustomerRecord endorseeEnterprise = requireEnterprise(
            request.getEndorseeChannelCode(),
            request.getEndorseeParticipantIdentifier(),
            "被背书人"
        );
        boolean sameAccount = request.getEndorserChannelCode().equals(request.getEndorseeChannelCode())
            && request.getEndorserParticipantIdentifier()
                .equals(request.getEndorseeParticipantIdentifier());
        boolean sameSocCode = endorserEnterprise.getSocCode() != null
            && !endorserEnterprise.getSocCode().trim().isEmpty()
            && endorserEnterprise.getSocCode().equals(endorseeEnterprise.getSocCode());
        if (sameAccount || sameSocCode) {
            throw new BusinessValidationException(
                "SELF_ENDORSEMENT_FORBIDDEN",
                "背书人与被背书人不能为同一企业"
            );
        }
        BigDecimal amount = request.getPackageAmount();
        if (amount == null || amount.signum() <= 0) {
            throw new BusinessValidationException("AMOUNT_INVALID", "背书金额必须大于零");
        }
        BigDecimal standard = request.getStandardAmount() == null ? bill.getStandardAmount() : request.getStandardAmount();
        if (request.getStandardAmount() != null
            && bill.getStandardAmount() != null
            && request.getStandardAmount().compareTo(bill.getStandardAmount()) != 0) {
            throw new BusinessValidationException(
                "STANDARD_AMOUNT_MISMATCH",
                "背书标准金额必须与票据主档标准金额一致"
            );
        }
        if (standard != null && standard.signum() > 0 && amount.remainder(standard).signum() != 0) {
            throw new BusinessValidationException("AMOUNT_NOT_STANDARD_MULTIPLE", "背书金额不是标准金额整数倍");
        }
        validateSubrange(request.getSubrange(), bill);
        validateSplit(request, bill, amount, standard);
        BigDecimal heldAmount = heldAmount(bill);
        if (heldAmount != null && amount.compareTo(heldAmount) > 0) {
            throw new BusinessValidationException(
                "ENDORSEMENT_AMOUNT_EXCEEDS_HOLDING",
                "背书金额不得超过当前持有金额"
            );
        }
    }

    /**
     * 校验部分背书是否允许拆包以及金额是否与子票区间匹配。
     *
     * @param request 背书申请。
     * @param bill 当前票据。
     * @param amount 背书金额。
     * @param standard 标准金额。
     */
    private void validateSplit(
        ParsedXmlMessage request,
        BillRecord bill,
        BigDecimal amount,
        BigDecimal standard
    ) {
        if (amount.compareTo(bill.getFaceAmount()) >= 0) {
            long[] parts = rangeParts(request.getSubrange());
            if (parts != null
                && bill.getRangeEndNo() != null
                && parts[1] < bill.getRangeEndNo()) {
                throw new BusinessValidationException(
                    "SUBRANGE_AMOUNT_MISMATCH",
                    "全额背书的子票区间必须覆盖当前持有区间"
                );
            }
            return;
        }
        if (bill.getSplitFlag() == null || bill.getSplitFlag() != 1) {
            throw new BusinessValidationException(
                "BILL_SPLIT_NOT_ALLOWED",
                "票据已标记不可分包"
            );
        }
        long[] parts = rangeParts(request.getSubrange());
        if (parts == null || bill.getRangeEndNo() == null || parts[1] >= bill.getRangeEndNo()) {
            throw new BusinessValidationException(
                "SUBRANGE_INVALID",
                "部分背书必须保留剩余子票区间"
            );
        }
        BigDecimal expected = (standard == null ? BigDecimal.ZERO : standard)
            .multiply(BigDecimal.valueOf(parts[1] - parts[0] + 1));
        if (expected.signum() <= 0 || amount.compareTo(expected) != 0) {
            throw new BusinessValidationException(
                "SUBRANGE_AMOUNT_MISMATCH",
                "背书金额必须等于子票区间对应金额"
            );
        }
    }

    /**
     * 解析子票区间起止序号。
     *
     * @param subrange 子票区间。
     * @return 返回起止序号；格式错误时返回 null。
     */
    private long[] rangeParts(String subrange) {
        if (subrange == null) {
            return null;
        }
        String[] values = subrange.split(",");
        if (values.length != 2) {
            return null;
        }
        try {
            return new long[] {
                Long.parseLong(values[0]),
                Long.parseLong(values[1])
            };
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    /**
     * 提取子票区间起始序号，用于拆包后按持有人和区间定位票据。
     *
     * @param subrange 子票区间。
     * @return 返回起始序号；格式无效时返回 null。
     */
    private Long rangeStart(String subrange) {
        long[] parts = rangeParts(subrange);
        return parts == null ? null : parts[0];
    }

    /**
     * 校验背书参与方必须是已报备企业，不能使用机构参与者主体。
     *
     * <p>实现要点：按渠道和主体识别代码查询企业主数据，未命中时拒绝背书。
     *
     * @param channelCode 业务办理渠道代码。
     * @param identifier 企业主体识别代码。
     * @param role 参与方角色名称。
     */
    private com.finance.billsim.domain.EnterpriseCustomerRecord requireEnterprise(
        String channelCode,
        String identifier,
        String role
    ) {
        com.finance.billsim.domain.EnterpriseCustomerRecord enterprise =
            subjectMapper.findEnterpriseByIdentifier(channelCode, identifier);
        if (enterprise == null) {
            throw new BusinessValidationException(
                "ENDORSEMENT_PARTY_NOT_ENTERPRISE",
                role + "必须为企业"
            );
        }
        return enterprise;
    }

    /**
     * 返回当前持票人持有的票据（包）金额。
     *
     * <p>实现要点：以票据主档的票面金额作为当前持有金额，背书金额不得超过该值。
     *
     * @param bill 当前票据，提供票面金额和当前持有区间。
     *
     * @return 返回持有金额。
     */
    private BigDecimal heldAmount(BillRecord bill) {
        return bill.getFaceAmount();
    }

    /**
     * 校验`Subrange`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param subrange 12 位起止序号组成的包含端点子票区间。
     * @param bill 票据对象，类型为 `BillRecord`，作为“validateSubrange”处理的输入。
     */
    private void validateSubrange(String subrange, BillRecord bill) {
        if (subrange == null || subrange.isEmpty()) {
            throw new BusinessValidationException("SUBRANGE_MISSING", "普通背书必须填写子票区间");
        }
        if ("0".equals(subrange)
            && bill.getRangeStartNo() == null
            && bill.getRangeEndNo() == null) {
            // 不可分包票据以整包标识 0 表达，不参与子票区间起止校验。
            return;
        }
        String[] values = subrange.split(",");
        if (values.length != 2) {
            throw new BusinessValidationException("SUBRANGE_INVALID", "子票区间格式错误");
        }
        try {
            long start = Long.parseLong(values[0]);
            long end = Long.parseLong(values[1]);
            if (start > end) {
                throw new BusinessValidationException("SUBRANGE_INVALID", "子票区间起始值大于结束值");
            }
            if (bill.getRangeStartNo() != null && start != bill.getRangeStartNo()) {
                throw new BusinessValidationException("SUBRANGE_START_INVALID", "子票区间起始序号与持有区间不一致");
            }
            if (bill.getRangeEndNo() != null && end > bill.getRangeEndNo()) {
                throw new BusinessValidationException("SUBRANGE_OUT_OF_RANGE", "子票区间超出当前持有范围");
            }
        } catch (NumberFormatException exception) {
            throw new BusinessValidationException("SUBRANGE_INVALID", "子票区间必须为数字");
        }
    }

    /**
     * 生成业务案例所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param sameParticipant 交易双方是否映射为同一参与机构。
     *
     * @return 返回读取、创建或更新后的 `BusinessCaseRecord` 记录。
     */
    private BusinessCaseRecord createBusinessCase(
        MessageRecord source,
        ParsedXmlMessage request,
        boolean sameParticipant
    ) {
        BusinessCaseRecord businessCase = new BusinessCaseRecord();
        businessCase.setBusinessType("ENDORSEMENT");
        businessCase.setBusinessStatus("APPLICATION_ACCEPTED");
        businessCase.setRootMessageInstanceId(source.getId());
        businessCase.setBusinessKey("ENDORSEMENT:" + request.getPackageNo() + ":" + request.getMessageId());
        businessCase.setInitiatorParticipantCode(
            orchestrationService.applicantParticipantCode(source, request.getEndorserChannelCode())
        );
        businessCase.setCounterpartyParticipantCode(participantCode(request.getEndorseeChannelCode()));
        businessCase.setSameParticipantFlag(sameParticipant ? 1 : 0);
        businessCase.setCurrentStep("APPLICATION_ACCEPTED");
        businessMapper.insertBusinessCase(businessCase);
        return businessCase;
    }

    /**
     * 生成背书所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；把新建记录写入数据库并保留业务关联。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“createEndorsement”处理的输入。
     * @param businessCaseId 业务案例主键。
     *
     * @return 返回读取、创建或更新后的 `EndorsementRecord` 记录。
     */
    private EndorsementRecord createEndorsement(
        MessageRecord source,
        ParsedXmlMessage request,
        BillRecord bill,
        Long businessCaseId
    ) {
        EndorsementRecord endorsement = new EndorsementRecord();
        endorsement.setBusinessCaseId(businessCaseId);
        endorsement.setApplicationMessageInstanceId(source.getId());
        endorsement.setBillId(bill.getId());
        endorsement.setPackageNo(request.getPackageNo());
        endorsement.setSubrange(request.getSubrange());
        endorsement.setSubrangeEndNo(request.getExtensions().get("CdRangeEnd"));
        endorsement.setEndorsementAmount(request.getPackageAmount());
        endorsement.setStandardAmount(request.getStandardAmount());
        endorsement.setTransferabilityMark(request.getTransferabilityMark());
        endorsement.setEndorserParticipantCode(participantCode(request.getEndorserChannelCode()));
        endorsement.setEndorserParticipantIdentifier(request.getEndorserParticipantIdentifier());
        endorsement.setEndorseeParticipantCode(participantCode(request.getEndorseeChannelCode()));
        endorsement.setEndorseeParticipantIdentifier(request.getEndorseeParticipantIdentifier());
        endorsement.setEndorseeChannelCode(request.getEndorseeChannelCode());
        endorsement.setApplicationStatus("APPLIED");
        businessMapper.insertEndorsement(endorsement);
        return endorsement;
    }

    /**
     * 更新`ApplicationState`相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：计算并写入新的业务状态、流通标志、持票人或限制字段；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“applyApplicationState”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“applyApplicationState”处理的输入。
     * @param endorsement 背书对象，类型为 `EndorsementRecord`，作为“applyApplicationState”处理的输入。
     */
    private void applyApplicationState(
        MessageRecord source,
        ParsedXmlMessage request,
        BillRecord bill,
        BusinessCaseRecord businessCase,
        EndorsementRecord endorsement
    ) {
        String oldStatus = bill.getBillStatus();
        String oldFlag = bill.getCirculationFlag();
        bill.setPreviousCirculationFlag(oldFlag);
        Long oldVersion = bill.getVersionNo();
        int updated = businessMapper.updateBillState(
            bill.getId(),
            "已收票",
            "处理中",
            bill.getTransferabilityMark(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderChannelCode(),
            oldVersion
        );
        if (updated != 1) {
            throw new IllegalStateException("票据状态并发更新失败：" + bill.getPackageNo());
        }
        bill.setCirculationFlag("处理中");
        bill.setVersionNo(oldVersion + 1);

        BillStateEventRecord event = new BillStateEventRecord();
        event.setBillId(bill.getId());
        event.setBusinessCaseId(businessCase.getId());
        event.setTriggerMessageInstanceId(source.getId());
        event.setEventType("ENDORSEMENT_APPLIED");
        event.setOldBillStatus(oldStatus);
        event.setNewBillStatus("已收票");
        event.setOldCirculationFlag(oldFlag);
        event.setNewCirculationFlag("处理中");
        event.setOldHolderParticipantCode(bill.getCurrentHolderParticipantCode());
        event.setNewHolderParticipantCode(bill.getCurrentHolderParticipantCode());
        event.setEventTime(LocalDateTime.now(clock));
        event.setOperatorType("SYSTEM");
        event.setOperatorId("exchange-simulator");
        businessMapper.insertBillStateEvent(event);
    }

    /**
     * 生成申请确认所需的业务对象、XML 片段或执行结果，并保存报文实例、登记下行任务。
     *
     * <p>实现要点：保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     */
    private void generateApplicationConfirmation(MessageRecord source, ParsedXmlMessage request) {
        String messageId = messageIdService.nextExchangeMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String xml = xmlWriter.cim001(
            messageId,
            now,
            request.getMessageId(),
            request.getMessageCreatedAt(),
            properties.getSuccessCode(),
            "背书申请已受理",
            null,
            request.getExtensions().get("CdRangeEnd") == null
                ? null
                : request.getSubrange()
        );
        String applicantChannel = orchestrationService.applicantChannel(
            source,
            request.getEndorserChannelCode()
        );
        TransportHeader header = headerFactory.outgoing(
            "CIM.001.002",
            messageId,
            properties.getExchangeChannelCode(),
            applicantChannel,
            applicantChannel,
            request.getEndorseeChannelCode(),
            "D"
        );
        MessageRecord confirmation = messageRecorder.recordGenerated(
            "CIM.001.002",
            xml,
            header,
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            source.getBusinessCaseId(),
            "EXCHANGE",
            orchestrationService.logicalDirectionTo(applicantChannel),
            "GENERATED"
        );
        outboxService.enqueueToA(confirmation, 1);
    }

    /**
     * 生成`wardAndDetail`所需的业务对象、XML 片段或执行结果，并保存报文实例、登记下行任务。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“generateForwardAndDetail”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“generateForwardAndDetail”处理的输入。
     */
    private void generateForwardAndDetail(
        MessageRecord source,
        ParsedXmlMessage request,
        BillRecord bill,
        BusinessCaseRecord businessCase
    ) {
        String targetChannel = request.getEndorseeChannelCode();
        String applicantChannel = orchestrationService.applicantChannel(
            source,
            request.getEndorserChannelCode()
        );
        boolean sameParticipant = sameParticipant(request, bill);
        boolean callback = properties.isExternalCallbackChannel(targetChannel);
        String forwardId = messageIdService.nextExchangeMessageId();
        LocalDateTime now = LocalDateTime.now(clock);
        String forwardXml = xmlWriter.cim003(
            forwardId,
            now,
            request.getMainBodyXml(),
            originalTag(source.getMessageCode()),
            !sameParticipant(request, bill),
            request.getPackageNo(),
            request.getSubrange(),
            request.getPackageAmount(),
            request.getStandardAmount(),
            bill.getBillType(),
            bill.getBillSource(),
            bill.getIssueDate(),
            bill.getDueDate(),
            forwardedExtensions(request)
        );
        TransportHeader forwardHeader = headerFactory.outgoing(
            "CIM.003.002",
            forwardId,
            properties.getExchangeChannelCode(),
            targetChannel,
            applicantChannel,
            targetChannel,
            "D"
        );
        MessageRecord forward = messageRecorder.recordGenerated(
            "CIM.003.002",
            forwardXml,
            forwardHeader,
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            businessCase.getId(),
            "EXCHANGE",
            orchestrationService.logicalDirectionTo(targetChannel),
            callback ? "GENERATED" : "COMPLETED"
        );
        if (callback) {
            outboxService.enqueueToA(forward, 2);
        }

        String detailId = messageIdService.nextExchangeMessageId();
        Cim025Detail detailContent = cim025Assembler.assemble(bill);
        String detailXml = xmlWriter.cim025(
            detailId,
            LocalDateTime.now(clock),
            request.getMessageId(),
            request.getMessageCreatedAt(),
            bill.getPackageNo(),
            request.getSubrange(),
            request.getPackageAmount(),
            request.getStandardAmount(),
            bill.getBillType(),
            bill.getBillSource(),
            bill.getIssueDate(),
            bill.getDueDate(),
            bill.getBillStatus(),
            bill.getCirculationFlag(),
            bill.getRiskStatus(),
            bill.getCurrentHolderChannelCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getTransferabilityMark(),
            detailContent
        );
        TransportHeader detailHeader = headerFactory.outgoing(
            "CIM.025.001",
            detailId,
            properties.getExchangeChannelCode(),
            targetChannel,
            applicantChannel,
            targetChannel,
            "D"
        );
        MessageRecord detail = messageRecorder.recordGenerated(
            "CIM.025.001",
            detailXml,
            detailHeader,
            source.getCorrelationId(),
            source.getId(),
            forward.getId(),
            businessCase.getId(),
            "EXCHANGE",
            orchestrationService.logicalDirectionTo(targetChannel),
            callback ? "GENERATED" : "COMPLETED"
        );
        if (callback) {
            outboxService.enqueueToA(detail, 3);
        }
    }

    /**
     * 执行`VirtualAcceptance`的完整业务步骤，协调业务记录、票据状态和应答；任一步失败都会终止当前处理。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“performVirtualAcceptance”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“performVirtualAcceptance”处理的输入。
     * @param endorsement 背书对象，类型为 `EndorsementRecord`，作为“performVirtualAcceptance”处理的输入。
     * @param accepted 业务对手方是否接受当前申请。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String performVirtualAcceptance(
        MessageRecord source,
        ParsedXmlMessage request,
        BillRecord bill,
        BusinessCaseRecord businessCase,
        EndorsementRecord endorsement,
        boolean accepted
    ) {
        String endorseeChannel = request.getEndorseeChannelCode();
        String endorseeIdentifier = request.getEndorseeParticipantIdentifier();
        String applicantChannel = orchestrationService.applicantChannel(
            source,
            request.getEndorserChannelCode()
        );
        String bResponseId = messageIdService.nextVirtualBMessageId();
        String responseXml = xmlWriter.cim004(
            bResponseId,
            LocalDateTime.now(clock),
            request.getMessageId(),
            request.getMessageCreatedAt(),
            endorseeChannel,
            endorseeIdentifier,
            accepted ? "SU00" : "SU01",
            null,
            accepted ? "模拟机构B同意签收" : "模拟机构B拒绝签收",
            null,
            false
        );
        TransportHeader bHeader = headerFactory.outgoing(
            "CIM.004.002",
            bResponseId,
            endorseeChannel,
            properties.getExchangeChannelCode(),
            applicantChannel,
            endorseeChannel,
            "U"
        );
        MessageRecord bResponse = messageRecorder.recordGenerated(
            "CIM.004.002",
            responseXml,
            bHeader,
            source.getCorrelationId(),
            source.getId(),
            null,
            businessCase.getId(),
            "VIRTUAL_B",
            "B_TO_EX",
            "COMPLETED"
        );

        String bConfirmId = messageIdService.nextExchangeMessageId();
        String bConfirmXml = xmlWriter.cim001(
            bConfirmId,
            LocalDateTime.now(clock),
            request.getMessageId(),
            request.getMessageCreatedAt(),
            properties.getSuccessCode(),
            "机构B签收报文已接收",
            null
        );
        TransportHeader bConfirmHeader = headerFactory.outgoing(
            "CIM.001.002",
            bConfirmId,
            properties.getExchangeChannelCode(),
            endorseeChannel,
            endorseeChannel,
            applicantChannel,
            "D"
        );
        messageRecorder.recordGenerated(
            "CIM.001.002",
            bConfirmXml,
            bConfirmHeader,
            source.getCorrelationId(),
            source.getId(),
            bResponse.getId(),
            businessCase.getId(),
            "EXCHANGE",
            orchestrationService.logicalDirectionTo(endorseeChannel),
            "COMPLETED"
        );

        String finalResponseId = messageIdService.nextExchangeMessageId();
        String finalXml = xmlWriter.cim004(
            finalResponseId,
            LocalDateTime.now(clock),
            request.getMessageId(),
            request.getMessageCreatedAt(),
            endorseeChannel,
            endorseeIdentifier,
            accepted ? "SU00" : "SU01",
            null,
            accepted ? "背书签收成功" : "背书签收失败",
            null,
            true
        );
        TransportHeader finalHeader = headerFactory.outgoing(
            "CIM.004.002",
            finalResponseId,
            properties.getExchangeChannelCode(),
            applicantChannel,
            applicantChannel,
            endorseeChannel,
            "D"
        );
        MessageRecord finalResponse = messageRecorder.recordGenerated(
            "CIM.004.002",
            finalXml,
            finalHeader,
            source.getCorrelationId(),
            source.getId(),
            bResponse.getId(),
            businessCase.getId(),
            "EXCHANGE",
            orchestrationService.logicalDirectionTo(applicantChannel),
            "GENERATED"
        );
        outboxService.enqueueToA(finalResponse, 4);

        businessMapper.insertVirtualAction(
            businessCase.getId(),
            "ENDORSE_ACCEPT",
            participantCode(endorseeChannel),
            source.getId(),
            bResponse.getId(),
            "AUTO",
            accepted ? "SUCCEEDED" : "REJECTED",
            "ENDORSE:" + request.getMessageId()
        );

        if (accepted) {
            applyAcceptedState(source, request, bill, businessCase);
            businessMapper.updateEndorsementStatus(
                endorsement.getId(),
                "ACCEPTED",
                bResponse.getId(),
                null
            );
            assignBehaviorSeq(endorsement);
            businessCase.setBusinessStatus("COMPLETED");
            businessMapper.updateBusinessCaseStatus(businessCase.getId(), "COMPLETED", "ENDORSEMENT_ACCEPTED");
            return "accepted by virtual participant B";
        } else {
            // 按 CPES 规范：发起业务申请时已分包的票据，拒签后保持已分包区间，不做反合并。
            applyRejectedState(source, bill, businessCase);
            businessMapper.updateEndorsementStatus(
                endorsement.getId(),
                "REJECTED",
                bResponse.getId(),
                "virtual participant B rejected"
            );
            businessMapper.updateBusinessCaseStatus(businessCase.getId(), "REJECTED", "ENDORSEMENT_REJECTED");
            return "rejected by virtual participant B";
        }
    }

    /**
     * 给已签收背书分配票据行为流水号。
     *
     * <p>实现要点：签收状态更新后按票据包内已签收背书的数量取号，同一包号内递增；
     * 已存在流水号时保持不变，避免重复受理改写历史编号。
     *
     * @param endorsement 已签收的背书记录。
     */
    private void assignBehaviorSeq(EndorsementRecord endorsement) {
        if (endorsement.getBehaviorSeq() != null
            && !endorsement.getBehaviorSeq().trim().isEmpty()) {
            return;
        }
        int sequence = businessMapper.countAcceptedEndorsements(
            endorsement.getPackageNo()
        );
        businessMapper.updateEndorsementBehaviorSeq(
            endorsement.getId(),
            String.valueOf(sequence)
        );
    }

    /**
     * 更新`AcceptedState`相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“applyAcceptedState”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“applyAcceptedState”处理的输入。
     */
    private void applyAcceptedState(
        MessageRecord source,
        ParsedXmlMessage request,
        BillRecord bill,
        BusinessCaseRecord businessCase
    ) {
        String finalFlag = "EM01".equals(request.getTransferabilityMark()) ? "不可转让" : "可流通";
        String finalMark = request.getTransferabilityMark() == null ? "EM00" : request.getTransferabilityMark();
        String newHolderCode = participantCode(request.getEndorseeChannelCode());
        Long version = bill.getVersionNo();
        int updated = businessMapper.updateBillState(
            bill.getId(),
            "已收票",
            finalFlag,
            finalMark,
            newHolderCode,
            request.getEndorseeParticipantIdentifier(),
            request.getEndorseeChannelCode(),
            version
        );
        if (updated != 1) {
            throw new IllegalStateException("票据状态并发更新失败：" + bill.getPackageNo());
        }
        bill.setVersionNo(version + 1);
        BillStateEventRecord event = new BillStateEventRecord();
        event.setBillId(bill.getId());
        event.setBusinessCaseId(businessCase.getId());
        event.setTriggerMessageInstanceId(source.getId());
        event.setEventType("ENDORSEMENT_ACCEPTED");
        event.setOldBillStatus("已收票");
        event.setNewBillStatus("已收票");
        event.setOldCirculationFlag("处理中");
        event.setNewCirculationFlag(finalFlag);
        event.setOldHolderParticipantCode(bill.getCurrentHolderParticipantCode());
        event.setNewHolderParticipantCode(newHolderCode);
        event.setEventTime(LocalDateTime.now(clock));
        event.setOperatorType("SYSTEM");
        event.setOperatorId("virtual-participant-b");
        businessMapper.insertBillStateEvent(event);
    }

    /**
     * 更新`RejectedState`相关的业务状态、关系或处理结果。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param bill 票据对象，类型为 `BillRecord`，作为“applyRejectedState”处理的输入。
     * @param businessCase 业务案例对象，类型为 `BusinessCaseRecord`，作为“applyRejectedState”处理的输入。
     */
    private void applyRejectedState(
        MessageRecord source,
        BillRecord bill,
        BusinessCaseRecord businessCase
    ) {
        String previousFlag = bill.getPreviousCirculationFlag() == null
            ? "可流通"
            : bill.getPreviousCirculationFlag();
        Long version = bill.getVersionNo();
        int updated = businessMapper.updateBillState(
            bill.getId(),
            "已收票",
            previousFlag,
            bill.getTransferabilityMark(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier(),
            bill.getCurrentHolderChannelCode(),
            version
        );
        if (updated != 1) {
            throw new IllegalStateException("票据状态并发更新失败：" + bill.getPackageNo());
        }
        bill.setVersionNo(version + 1);
        BillStateEventRecord event = new BillStateEventRecord();
        event.setBillId(bill.getId());
        event.setBusinessCaseId(businessCase.getId());
        event.setTriggerMessageInstanceId(source.getId());
        event.setEventType("ENDORSEMENT_REJECTED");
        event.setOldBillStatus("已收票");
        event.setNewBillStatus("已收票");
        event.setOldCirculationFlag("处理中");
        event.setNewCirculationFlag(previousFlag);
        event.setOldHolderParticipantCode(bill.getCurrentHolderParticipantCode());
        event.setNewHolderParticipantCode(bill.getCurrentHolderParticipantCode());
        event.setEventTime(LocalDateTime.now(clock));
        event.setOperatorType("SYSTEM");
        event.setOperatorId("virtual-participant-b");
        businessMapper.insertBillStateEvent(event);
    }

    /**
     * 生成失败确认所需的业务对象、XML 片段或执行结果，并保存报文实例、登记下行任务。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param reason 拒绝、失败或状态恢复原因。
     */
    private void generateFailureConfirmation(
        MessageRecord source,
        ParsedXmlMessage request,
        String reason
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.cim001(
            messageId,
            LocalDateTime.now(clock),
            request.getMessageId(),
            request.getMessageCreatedAt(),
            properties.getFailureCode(),
            reason,
            null
        );
        String applicantChannel = orchestrationService.applicantChannel(
            source,
            request.getEndorserChannelCode()
        );
        TransportHeader header = headerFactory.outgoing(
            "CIM.001.002",
            messageId,
            properties.getExchangeChannelCode(),
            applicantChannel,
            applicantChannel,
            request.getEndorseeChannelCode(),
            "D"
        );
        MessageRecord confirmation = messageRecorder.recordGenerated(
            "CIM.001.002",
            xml,
            header,
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            source.getBusinessCaseId(),
            "EXCHANGE",
            orchestrationService.logicalDirectionTo(applicantChannel),
            "GENERATED"
        );
        outboxService.enqueueToA(confirmation, 1);
        messageMapper.markProcessed(
            source.getId(),
            "REJECTED",
            reason,
            properties.getFailureCode(),
            source.getBusinessCaseId()
        );
    }

    /**
     * 提取允许转发的扩展字段，避免把仅限当前节点的报文控制信息传给下游。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回 `Map<String, String>` 类型的处理结果。
     */
    private Map<String, String> forwardedExtensions(ParsedXmlMessage request) {
        Map<String, String> extensions = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> extension : request.getExtensions().entrySet()) {
            if ("CdRangeEnd".equals(extension.getKey())
                || extension.getKey().startsWith("Ordr")
                || "OrdrType".equals(extension.getKey())) {
                extensions.put(extension.getKey(), extension.getValue());
            }
        }
        return extensions;
    }

    /**
     * 根据当前机构、渠道或业务类别解析并返回参与者代码。
     *
     * <p>实现要点：统一委托编排服务解析静态配置或动态报备渠道对应的 9 位参与者代码，避免动态渠道回退 6 位渠道号。
     *
     * @param channelCode CPES 参与机构渠道代码。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String participantCode(String channelCode) {
        return orchestrationService.participantCode(channelCode);
    }

    /**
     * 把输入转换或比较为参与者所需的规范形式，不产生额外业务写入。
     *
     * <p>实现要点：对输入做纯转换、比较或空值保护，不访问数据库，也不改变业务状态。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bill 票据对象，类型为 `BillRecord`，作为“sameParticipant”处理的输入。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    private boolean sameParticipant(ParsedXmlMessage request, BillRecord bill) {
        String endorserChannel = request.getEndorserChannelCode() == null
            ? bill.getCurrentHolderChannelCode()
            : request.getEndorserChannelCode();
        return endorserChannel.equals(request.getEndorseeChannelCode());
    }

    /**
     * 根据业务报文编号确定应答中需要引用的原始报文节点名称。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param messageCode CPES 报文编号。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String originalTag(String messageCode) {
        String[] parts = messageCode.split("\\.");
        return parts.length >= 2 ? parts[0] + parts[1] : messageCode.replace(".", "");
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
        return value != null && value == 1;
    }
}
