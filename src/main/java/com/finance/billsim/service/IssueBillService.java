package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BillStateEventRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.EnterpriseCustomerRecord;
import com.finance.billsim.domain.EnterpriseSettlementAccountRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.ParticipantReference;
import com.finance.billsim.protocol.ParticipantRole;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TransportHeader;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 出票信息登记、标准金额校验、包号和子票区间生成。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `businessMapper`、`subjectMapper`、`messageMapper`、`messageRecorder`、`messageIdService`、`headerFactory`、`xmlWriter`、`outboxService`；主要入口包括 `IssueBillService`、`supports`、`handle`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class IssueBillService implements MessageHandler {
    private final BusinessMapper businessMapper;
    private final BusinessSubjectMapper subjectMapper;
    private final MessageMapper messageMapper;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final SimulatorXmlWriter xmlWriter;
    private final OutboxService outboxService;
    private final TradeSupportService tradeSupportService;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造 `IssueBillService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、主体持久化接口，用于读取或写入相关表、报文持久化接口，用于读取或写入相关表、留痕组件，用于保存报文、状态或协议失败现场、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、XML 报文体生成组件，按 XSD 顺序构造字段、待发送箱业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“IssueBillService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param subjectMapper 主体持久化接口，用于读取或写入相关表。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param messageRecorder 留痕组件，用于保存报文、状态或协议失败现场。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param xmlWriter XML 报文体生成组件，按 XSD 顺序构造字段。
     * @param outboxService 待发送箱业务组件，用于完成对应的校验、编排或持久化。
     * @param tradeSupportService 交易公开报文协作者，同时用于解析实际票据系统渠道。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“IssueBillService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public IssueBillService(
        BusinessMapper businessMapper,
        BusinessSubjectMapper subjectMapper,
        MessageMapper messageMapper,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        SimulatorXmlWriter xmlWriter,
        OutboxService outboxService,
        TradeSupportService tradeSupportService,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.subjectMapper = subjectMapper;
        this.messageMapper = messageMapper;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.xmlWriter = xmlWriter;
        this.outboxService = outboxService;
        this.tradeSupportService = tradeSupportService;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
        this.clock = clock;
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
        return "NES.001.001".equals(messageCode);
    }

    /**
     * 处理出票票据service报文：完成处理器特有的业务校验、状态/关系持久化，并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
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
        try {
            validate(request);
            // AC01 银票/财票使用 5，AC02 商票使用 6；其余 29 位由统一包号生成器组装。
            char typeIdentifier = "AC01".equals(request.getBillType()) ? '5' : '6';
            String packageNo = messageIdService.nextBillPackageNo(
                typeIdentifier,
                drawerPaymentSystemBankCode(request)
            );
            String subrange = calculateSubrange(request);
            BillRecord bill = createBill(source, request, packageNo, subrange);

            insertParty(bill.getId(), "DRAWER", request.getDrawerParticipantIdentifier(),
                request.getDrawerChannelCode());
            insertParty(bill.getId(), "ACCEPTOR", request.getAcceptorParticipantIdentifier(),
                request.getAcceptorChannelCode());
            insertParty(bill.getId(), "PAYEE", request.getPayeeParticipantIdentifier(),
                request.getPayeeChannelCode());

            BusinessCaseRecord businessCase = new BusinessCaseRecord();
            businessCase.setBusinessType("ISSUANCE");
            businessCase.setBusinessStatus("COMPLETED");
            businessCase.setRootMessageInstanceId(source.getId());
            businessCase.setBusinessKey("ISSUANCE:" + packageNo);
            businessCase.setInitiatorParticipantCode(
                tradeSupportService.ticketSystemParticipantCode(
                    source,
                    request.getDrawerChannelCode()
                )
            );
            businessCase.setCounterpartyParticipantCode(participantCode(request.getAcceptorChannelCode()));
            businessCase.setSameParticipantFlag(
                request.getDrawerChannelCode().equals(request.getAcceptorChannelCode()) ? 1 : 0
            );
            businessCase.setCurrentStep("ISSUED");
            businessMapper.insertBusinessCase(businessCase);
            source.setBusinessCaseId(businessCase.getId());

            BillStateEventRecord event = new BillStateEventRecord();
            event.setBillId(bill.getId());
            event.setBusinessCaseId(businessCase.getId());
            event.setTriggerMessageInstanceId(source.getId());
            event.setEventType("ISSUE_REGISTERED");
            event.setNewBillStatus("已出票");
            event.setNewCirculationFlag("待收票");
            event.setNewHolderParticipantCode(bill.getCurrentHolderParticipantCode());
            event.setEventTime(LocalDateTime.now(clock));
            event.setOperatorType("SYSTEM");
            event.setOperatorId("exchange-simulator");
            businessMapper.insertBillStateEvent(event);

            MessageRecord confirmation =
                generateSuccess(source, request, packageNo, subrange);
            // 出票包号在报文入站后才生成，成功时必须同步回写原报文和确认报文索引。
            messageMapper.attachBusinessReference(
                source.getId(),
                packageNo,
                subrange,
                businessCase.getId()
            );
            messageMapper.attachBusinessReference(
                confirmation.getId(),
                packageNo,
                subrange,
                businessCase.getId()
            );
            messageMapper.markProcessed(
                source.getId(),
                "COMPLETED",
                "ISSUE_REGISTERED",
                properties.getSuccessCode(),
                businessCase.getId()
            );
            return "bill issued: " + packageNo;
        } catch (BusinessValidationException exception) {
            generateFailure(source, request, exception.getCode() + ": " + exception.getMessage());
            return "rejected: " + exception.getMessage();
        }
    }

    /**
     * 校验出票主档创建前的关键不变量：CPES 介质、票种、出票阶段空包号、当前出票日、不超过六个月的到期边界、StdAmt=0.01、分包倍数和银票承兑人规则。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     */
    private void validate(ParsedXmlMessage request) {
        // 出票是票据主档的创建入口，标准金额只能从源头固定为一分钱。
        BillAmountRules.validateStandardAmount(request.getStandardAmount());
        if (!"ME02".equals(request.getMediaCode())) {
            throw new BusinessValidationException("MEDIA_NOT_CPES", "出票介质必须为 CPES 电票");
        }
        if (!"AC01".equals(request.getBillType()) && !"AC02".equals(request.getBillType())) {
            throw new BusinessValidationException("BILL_TYPE_INVALID", "票据种类必须为 AC01 或 AC02");
        }
        if (request.getPackageNo() != null || request.getSubrange() != null) {
            throw new BusinessValidationException("ISSUE_PACKAGE_ALREADY_SET", "出票登记时不得填写票据包号和子票区间");
        }
        if (request.getDrawerChannelCode() == null
            || request.getAcceptorChannelCode() == null
            || request.getPayeeChannelCode() == null
            || request.getDrawerParticipantIdentifier() == null
            || request.getAcceptorParticipantIdentifier() == null
            || request.getPayeeParticipantIdentifier() == null) {
            throw new BusinessValidationException("PARTICIPANT_MISSING", "出票人、承兑人和收款人信息必须完整");
        }
        if (request.getIssueDate() == null || request.getDueDate() == null) {
            throw new BusinessValidationException("DATE_MISSING", "出票日和到期日必须填写");
        }
        LocalDate today = businessDateProvider.currentDate();
        if (!today.equals(request.getIssueDate())) {
            throw new BusinessValidationException("ISSUE_DATE_INVALID", "出票日必须为当前系统工作日期");
        }
        if (!request.getDueDate().isAfter(request.getIssueDate())) {
            throw new BusinessValidationException("DUE_DATE_INVALID", "到期日必须晚于出票日");
        }
        if (request.getDueDate().isAfter(request.getIssueDate().plusMonths(6))) {
            throw new BusinessValidationException("DUE_DATE_OUT_OF_RANGE", "到期日与出票日间隔不得超过 6 个月");
        }
        if (request.getPackageAmount() == null
            || request.getPackageAmount().signum() <= 0
            || request.getPackageAmount().compareTo(new BigDecimal("1000000000")) > 0) {
            throw new BusinessValidationException("AMOUNT_INVALID", "出票金额必须在 0 到 10 亿之间");
        }
        if (!"0".equals(request.getSplitFlag()) && !"1".equals(request.getSplitFlag())) {
            throw new BusinessValidationException("SPLIT_FLAG_INVALID", "票据是否允许分包标识必须为 0 或 1");
        }
        validateAcceptorType(request);
        validateRecourseScope(request);
        if ("AC01".equals(request.getBillType())
            && request.getDrawerParticipantIdentifier().equals(request.getAcceptorParticipantIdentifier())) {
            throw new BusinessValidationException("ACCEPTOR_INVALID", "银票/财票承兑人不得与出票人相同");
        }
        validatePartyIdentity(request);
    }

    /**
     * 校验出票参与方不是同一法律主体。
     *
     * <p>实现要点：按企业主数据统一社会信用代码比较主体；银票/财票校验出票人与收款人，
     * 商票校验承兑人与收款人（银票/财票承兑人为机构参与者，不参与企业同一人比较）。
     * 商票允许出票人与收款人相同，仅拦截承兑人与收款人相同。
     *
     * <p>失败语义：参与方属于同一企业时抛出稳定业务错误，阻止票据主档落库。
     *
     * @param request 已完成协议解析的出票请求。
     */
    private void validatePartyIdentity(ParsedXmlMessage request) {
        EnterpriseCustomerRecord drawer = subjectMapper.findEnterpriseByIdentifier(
            request.getDrawerChannelCode(),
            request.getDrawerParticipantIdentifier()
        );
        EnterpriseCustomerRecord payee = subjectMapper.findEnterpriseByIdentifier(
            request.getPayeeChannelCode(),
            request.getPayeeParticipantIdentifier()
        );
        if (drawer == null) {
            throw new BusinessValidationException(
                "DRAWER_NOT_ENTERPRISE",
                "出票人必须为企业"
            );
        }
        if (payee == null) {
            throw new BusinessValidationException(
                "PAYEE_NOT_ENTERPRISE",
                "收款人必须为企业"
            );
        }
        if ("AC01".equals(request.getBillType()) && sameEnterprise(drawer, payee)) {
            throw new BusinessValidationException(
                "DRAWER_PAYEE_SAME",
                "银票/财票的出票人与收款人不能为同一人"
            );
        }
        if ("AC02".equals(request.getBillType())) {
            EnterpriseCustomerRecord acceptor = subjectMapper.findEnterpriseByIdentifier(
                request.getAcceptorChannelCode(),
                request.getAcceptorParticipantIdentifier()
            );
            if (sameEnterprise(acceptor, payee)) {
                throw new BusinessValidationException(
                    "ACCEPTOR_PAYEE_SAME",
                    "承兑人与收款人不能为同一人"
                );
            }
        }
    }

    /**
     * 校验票据追索权范围扩展属性。
     *
     * <p>当前规范只定义 OP01“仅向承兑人及其保证人追索”；填写时出票人、承兑人和
     * 收款人渠道都必须已加入有限追索服务白名单。
     *
     * @param request 出票登记申请。
     */
    private void validateRecourseScope(ParsedXmlMessage request) {
        String scope = request.getExtensions().get("RecRange");
        if (scope == null || scope.trim().isEmpty()) {
            return;
        }
        if (!"OP01".equals(scope.trim())) {
            throw new BusinessValidationException(
                "RECOURSE_SCOPE_INVALID",
                "票据追索权范围只支持 OP01"
            );
        }
        String[] channels = new String[] {
            request.getDrawerChannelCode(),
            request.getAcceptorChannelCode(),
            request.getPayeeChannelCode()
        };
        for (String channelCode : channels) {
            com.finance.billsim.domain.BusinessChannelRecord channel =
                subjectMapper.findChannel(channelCode);
            if (channel == null || "0".equals(channel.getLimitedRecourseFlag())) {
                throw new BusinessValidationException(
                    "LIMITED_RECOURSE_CHANNEL_NOT_PARTICIPATING",
                    "填写票据追索权范围时出票人、承兑人和收款人必须已加入有限追索服务"
                );
            }
        }
    }

    /**
     * 判断两个企业主体是否为同一法律主体。
     *
     * <p>实现要点：优先比较统一社会信用代码；主数据缺少社会信用代码时退化为比较企业主键，
     * 避免把同一企业的不同票据账户误判为不同主体。
     *
     * @param left 左侧企业主数据。
     * @param right 右侧企业主数据。
     *
     * @return 属于同一企业时返回 true。
     */
    private boolean sameEnterprise(
        EnterpriseCustomerRecord left,
        EnterpriseCustomerRecord right
    ) {
        if (left == null || right == null) {
            return false;
        }
        if (left.getSocCode() != null && right.getSocCode() != null) {
            return left.getSocCode().equals(right.getSocCode());
        }
        return left.getId() != null && left.getId().equals(right.getId());
    }

    /**
     * 校验票据种类与承兑人主体类型一致：银票/财票只能由机构参与者承兑，商票只能由企业承兑。
     *
     * <p>实现要点：同时查询当前渠道下的机构参与者主数据和企业主数据；AC01 禁止企业承兑人，AC02 禁止直接机构参与者承兑人。
     *
     * <p>失败语义：票据种类与承兑人主数据类型不匹配时抛出稳定业务错误，阻止票据主档落库。
     *
     * @param request 已完成协议解析的出票请求。
     */
    private void validateAcceptorType(ParsedXmlMessage request) {
        String channelCode = request.getAcceptorChannelCode();
        String identifier = request.getAcceptorParticipantIdentifier();
        BranchParticipantRecord institutionAcceptor =
            subjectMapper.findBranch(channelCode, identifier);
        boolean enterpriseAcceptor =
            subjectMapper.findEnterpriseByIdentifier(channelCode, identifier) != null;

        if ("AC01".equals(request.getBillType())
            && (enterpriseAcceptor
                || !isBankOrFinanceInstitution(institutionAcceptor))) {
            throw new BusinessValidationException(
                "ACCEPTOR_TYPE_INVALID",
                "银票/财票承兑人必须为银行或财务公司等金融机构参与者"
            );
        }
        if ("AC02".equals(request.getBillType())
            && (!enterpriseAcceptor || institutionAcceptor != null)) {
            throw new BusinessValidationException(
                "ACCEPTOR_TYPE_INVALID",
                "商票承兑人必须为企业等非金融机构承兑人"
            );
        }
    }

    /**
     * 判断直接机构参与者是否属于银行、农村信用社或企业集团财务公司。
     *
     * <p>实现要点：兼容当前虚拟主数据使用的 `BT01/BC01` 标识，同时识别基础数据中的中央银行、银行业机构和财务公司类别。
     *
     * @param institution 直接机构参与者主数据。
     *
     * @return 银票/财票允许承兑时返回 true。
     */
    private boolean isBankOrFinanceInstitution(
        BranchParticipantRecord institution
    ) {
        if (institution == null) {
            return false;
        }
        if ("BT01".equals(institution.getBranchType())) {
            return true;
        }
        String branchClass = institution.getBranchClass();
        if ("101".equals(branchClass) || "301".equals(branchClass)) {
            return true;
        }
        return branchClass != null
            && branchClass.matches("20[1-8]");
    }

    /**
     * 按业务不变量处理`drawerPaymentSystemBankCode`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String drawerPaymentSystemBankCode(ParsedXmlMessage request) {
        ParticipantReference drawer = request.getParticipant(ParticipantRole.DRAWER);
        String drawerBranchCode = null;
        if (drawer != null) {
            drawerBranchCode = drawer.hasDirectSubjectIdentifier()
                ? drawer.getIdentifier()
                : drawer.getBankOpenBranchId();
        }
        if (drawerBranchCode != null && drawerBranchCode.matches("\\d{12}")) {
            return drawerBranchCode;
        }

        SimulatorProperties.Participant configuredParticipant =
            properties.findByChannelCode(request.getDrawerChannelCode());
        String paymentSystemBankCode = null;
        if (drawerBranchCode != null) {
            BranchParticipantRecord drawerBranch =
                subjectMapper.findBranch(request.getDrawerChannelCode(), drawerBranchCode);
            if (drawerBranch != null) {
                paymentSystemBankCode = drawerBranch.getSystemBankCode();
            }
            if ((paymentSystemBankCode == null
                    || !paymentSystemBankCode.matches("\\d{12}"))
                && drawer.getIdentifier() != null
                && drawerBranchCode.matches("\\d{9}")) {
                String compatibilityBankCode = "000" + drawerBranchCode;
                EnterpriseSettlementAccountRecord settlementAccount =
                    subjectMapper.findSettlementAccount(
                        drawer.getIdentifier(),
                        compatibilityBankCode
                    );
                paymentSystemBankCode = settlementAccount == null
                    ? compatibilityBankCode
                    : settlementAccount.getOpenBankId();
            }
        } else if (configuredParticipant != null) {
            BranchParticipantRecord configuredBranch = subjectMapper.findBranch(
                request.getDrawerChannelCode(),
                configuredParticipant.getParticipantCode()
            );
            paymentSystemBankCode = configuredBranch == null
                ? configuredParticipant.getSystemBankCode()
                : configuredBranch.getSystemBankCode();
            if (paymentSystemBankCode == null) {
                paymentSystemBankCode = configuredParticipant.getSystemBankCode();
            }
        } else {
            paymentSystemBankCode = resolveDynamicDrawerSystemBankCode(request, drawer);
        }
        if (paymentSystemBankCode == null || !paymentSystemBankCode.matches("\\d{12}")) {
            throw new BusinessValidationException(
                "DRAWER_SYSTEM_BANK_CODE_INVALID",
                "无法从出票人开户行主数据取得 12 位支付系统行号"
            );
        }
        return paymentSystemBankCode;
    }

    /**
     * 为动态报备渠道解析未在报文中显式携带开户行时的 12 位支付系统行号。
     *
     * <p>实现要点：按出票渠道优先读取生效直连机构主数据的 12 位支付系统行号；
     * 若机构未配置或未命中，则回退查询出票企业生效银行结算账户的 12 位开户行号。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param drawer 出票人参与方引用，可能为空。
     *
     * @return 12 位支付系统行号；无法解析时返回 `null`。
     */
    private String resolveDynamicDrawerSystemBankCode(
        ParsedXmlMessage request,
        ParticipantReference drawer
    ) {
        String drawerChannel = request.getDrawerChannelCode();
        if (drawerChannel != null) {
            String resolvedBranchCode = participantCode(drawerChannel);
            if (resolvedBranchCode != null && !resolvedBranchCode.equals(drawerChannel)) {
                BranchParticipantRecord branch =
                    subjectMapper.findBranch(drawerChannel, resolvedBranchCode);
                if (branch != null
                    && branch.getSystemBankCode() != null
                    && branch.getSystemBankCode().matches("\\d{12}")) {
                    return branch.getSystemBankCode();
                }
            }
            for (BranchParticipantRecord branch : subjectMapper.findBranches()) {
                if (drawerChannel.equals(branch.getBusinessChannelCode())
                    && ("ACTIVE".equals(branch.getBranchStatus())
                        || "ST01".equals(branch.getBranchStatus()))
                    && branch.getSystemBankCode() != null
                    && branch.getSystemBankCode().matches("\\d{12}")) {
                    return branch.getSystemBankCode();
                }
            }
            if (drawer != null && drawer.getIdentifier() != null) {
                EnterpriseCustomerRecord enterprise = subjectMapper.findEnterpriseByIdentifier(
                    drawerChannel,
                    drawer.getIdentifier()
                );
                if (enterprise != null && enterprise.getId() != null) {
                    for (EnterpriseSettlementAccountRecord account
                        : subjectMapper.findSettlementAccountsByEnterpriseId(enterprise.getId())) {
                        if (("ACTIVE".equals(account.getAccountStatus())
                                || "ST01".equals(account.getAccountStatus()))
                            && account.getOpenBankId() != null
                            && account.getOpenBankId().matches("\\d{12}")) {
                            return account.getOpenBankId();
                        }
                    }
                }
            }
        }
        return null;
    }

    /**
     * 生成票据所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：计算并写入新的业务状态、流通标志、持票人或限制字段；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；把新建记录写入数据库并保留业务关联。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrange 12 位起止序号组成的包含端点子票区间。
     *
     * @return 返回读取、创建或更新后的 `BillRecord` 记录。
     */
    private BillRecord createBill(
        MessageRecord source,
        ParsedXmlMessage request,
        String packageNo,
        String subrange
    ) {
        boolean split = "1".equals(request.getSplitFlag());
        BillRecord bill = new BillRecord();
        bill.setPackageNo(packageNo);
        bill.setOriginalPackageNo(packageNo);
        bill.setRangeStartNo(split ? 1L : null);
        bill.setRangeEndNo(split ? rangeEnd(request) : null);
        bill.setMediaCode("ME02");
        bill.setBillType(request.getBillType());
        bill.setBillSource(request.getBillSource());
        bill.setFaceAmount(request.getPackageAmount());
        bill.setStandardAmount(BillAmountRules.STANDARD_AMOUNT);
        bill.setIssueDate(request.getIssueDate());
        bill.setDueDate(request.getDueDate());
        bill.setBillStatus("已出票");
        bill.setCirculationFlag("待收票");
        bill.setRiskStatus("RS00");
        bill.setTransferabilityMark(request.getTransferabilityMark());
        bill.setRecourseScope(request.getExtensions().get("RecRange"));
        bill.setCurrentHolderParticipantCode(participantCode(request.getDrawerChannelCode()));
        bill.setCurrentHolderParticipantIdentifier(request.getDrawerParticipantIdentifier());
        bill.setCurrentHolderChannelCode(request.getDrawerChannelCode());
        bill.setDrawerParticipantCode(participantCode(request.getDrawerChannelCode()));
        bill.setDrawerParticipantIdentifier(request.getDrawerParticipantIdentifier());
        bill.setDrawerChannelCode(request.getDrawerChannelCode());
        bill.setAcceptorParticipantCode(participantCode(request.getAcceptorChannelCode()));
        bill.setAcceptorParticipantIdentifier(request.getAcceptorParticipantIdentifier());
        bill.setAcceptorChannelCode(request.getAcceptorChannelCode());
        bill.setPayeeParticipantCode(participantCode(request.getPayeeChannelCode()));
        bill.setPayeeParticipantIdentifier(request.getPayeeParticipantIdentifier());
        bill.setPayeeChannelCode(request.getPayeeChannelCode());
        bill.setSplitFlag(split ? 1 : 0);
        bill.setFrozenFlag(0);
        bill.setStopPaymentFlag(0);
        bill.setSettledFlag(0);
        businessMapper.insertBill(bill);
        return bill;
    }

    /**
     * 根据 CdSplit 和标准金额计算票据子票区间。不可分包票据返回 0；可分包票据按票面金额包含的一分钱单位数生成 1..N 的完整区间。
     *
     * <p>实现要点：直接执行精确计算并返回结果，不产生持久化副作用。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String calculateSubrange(ParsedXmlMessage request) {
        if ("0".equals(request.getSplitFlag())) {
            return "0";
        }
        // 区间包含端点，金额 500.00 元对应 1..50000 个一分钱单位。
        long end = rangeEnd(request);
        return String.format("%012d,%012d", 1L, end);
    }

    /**
     * 计算或汇总`End`，使用项目约定的金额、比例和计息精度。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    private long rangeEnd(ParsedXmlMessage request) {
        if (request.getStandardAmount() == null) {
            throw new BusinessValidationException("STANDARD_AMOUNT_MISSING", "可分包票据必须填写标准金额");
        }
        // 使用精确十进制除法，禁止通过四舍五入掩盖金额不是整数分的问题。
        return BillAmountRules.units(request.getPackageAmount());
    }

    /**
     * 生成成功所需的业务对象、XML 片段或执行结果，并保存报文实例、登记下行任务。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param packageNo 30 位 CPES 票据包号。
     * @param subrange 12 位起止序号组成的包含端点子票区间。
     *
     * @return 返回已生成并持久化的出票确认报文。
     */
    private MessageRecord generateSuccess(
        MessageRecord source,
        ParsedXmlMessage request,
        String packageNo,
        String subrange
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        String xml = xmlWriter.cim001(
            messageId,
            LocalDateTime.now(clock),
            request.getMessageId(),
            request.getMessageCreatedAt(),
            properties.getSuccessCode(),
            "出票信息登记成功",
            packageNo,
            subrange
        );
        String applicantChannel = tradeSupportService.ticketSystemChannel(
            source,
            request.getDrawerChannelCode()
        );
        TransportHeader header = headerFactory.outgoing(
            "CIM.001.002",
            messageId,
            properties.getExchangeChannelCode(),
            applicantChannel,
            applicantChannel,
            request.getAcceptorChannelCode(),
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
            tradeSupportService.logicalDirectionTo(applicantChannel),
            "GENERATED"
        );
        outboxService.enqueueToA(confirmation, 1);
        return confirmation;
    }

    /**
     * 生成失败所需的业务对象、XML 片段或执行结果，并保存报文实例、登记下行任务。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param reason 拒绝、失败或状态恢复原因。
     */
    private void generateFailure(MessageRecord source, ParsedXmlMessage request, String reason) {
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
        String applicantChannel = tradeSupportService.ticketSystemChannel(
            source,
            request.getDrawerChannelCode()
        );
        TransportHeader header = headerFactory.outgoing(
            "CIM.001.002",
            messageId,
            properties.getExchangeChannelCode(),
            applicantChannel,
            applicantChannel,
            request.getAcceptorChannelCode(),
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
            tradeSupportService.logicalDirectionTo(applicantChannel),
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
     * 新增参与方记录，并补齐主键、时间或状态等持久化字段。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联。
     *
     * @param billId 票据主档数据库主键。
     * @param role 报文参与者业务角色。
     * @param subjectIdentifier 主体相关主体识别代码。
     * @param channelCode CPES 参与机构渠道代码。
     */
    private void insertParty(
        Long billId,
        String role,
        String subjectIdentifier,
        String channelCode
    ) {
        businessMapper.insertBillPartyRole(
            billId,
            role,
            participantCode(channelCode),
            channelCode,
            subjectIdentifier
        );
    }

    /**
     * 根据当前机构、渠道或业务类别解析并返回参与者代码。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param channelCode CPES 参与机构渠道代码。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String participantCode(String channelCode) {
        if (properties.getParticipantA().getChannelCode().equals(channelCode)) {
            return properties.getParticipantA().getParticipantCode();
        }
        if (properties.getParticipantB().getChannelCode().equals(channelCode)) {
            return properties.getParticipantB().getParticipantCode();
        }
        if (properties.getExchangeChannelCode().equals(channelCode)) {
            return properties.getExchangeParticipantCode();
        }
        for (com.finance.billsim.domain.BranchParticipantRecord branch
            : subjectMapper.findBranches()) {
            if (channelCode.equals(branch.getBusinessChannelCode())
                && ("ACTIVE".equals(branch.getBranchStatus())
                    || "ST01".equals(branch.getBranchStatus()))) {
                return branch.getParticipantCode();
            }
        }
        return channelCode;
    }
}
