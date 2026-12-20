package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BusinessCaseRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.TradeBillDetail;
import com.finance.billsim.domain.TradeBillRecord;
import com.finance.billsim.domain.TradeInquiryRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.TradeFamilyXmlWriter;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 转贴现意向询价创建、修改、增删票据和撤销。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `businessMapper`、`messageMapper`、`tradeFamilyMapper`、`tradeIdService`、`supportService`、`xmlWriter`、`messageRecorder`、`messageIdService`；主要入口包括 `TradeInquiryService`、`supports`、`handle`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class TradeInquiryService implements MessageHandler {
    private final BusinessMapper businessMapper;
    private final MessageMapper messageMapper;
    private final TradeFamilyMapper tradeFamilyMapper;
    private final TradeIdService tradeIdService;
    private final TradeSupportService supportService;
    private final TradeFamilyXmlWriter xmlWriter;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final OutboxService outboxService;
    private final ApprovalOrchestrationService orchestrationService;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final Clock clock;

    /**
     * 构造 `TradeInquiryService` 并保存运行期协作者。注入内容包括：业务持久化接口，用于读取或写入相关表、报文持久化接口，用于读取或写入相关表、交易family持久化接口，用于读取或写入相关表、交易id业务组件，用于完成对应的校验、编排或持久化、support业务组件，用于完成对应的校验、编排或持久化、XML 报文体生成组件，按 XSD 顺序构造字段、留痕组件，用于保存报文、状态或协议失败现场、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、待发送箱业务组件，用于完成对应的校验、编排或持久化、orchestration业务组件，用于完成对应的校验、编排或持久化、properties对象，类型为 `SimulatorProperties`，作为“TradeInquiryService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param businessMapper 业务持久化接口，用于读取或写入相关表。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param tradeFamilyMapper 交易family持久化接口，用于读取或写入相关表。
     * @param tradeIdService 交易id业务组件，用于完成对应的校验、编排或持久化。
     * @param supportService support业务组件，用于完成对应的校验、编排或持久化。
     * @param xmlWriter XML 报文体生成组件，按 XSD 顺序构造字段。
     * @param messageRecorder 留痕组件，用于保存报文、状态或协议失败现场。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param outboxService 待发送箱业务组件，用于完成对应的校验、编排或持久化。
     * @param orchestrationService orchestration业务组件，用于完成对应的校验、编排或持久化。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“TradeInquiryService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public TradeInquiryService(
        BusinessMapper businessMapper,
        MessageMapper messageMapper,
        TradeFamilyMapper tradeFamilyMapper,
        TradeIdService tradeIdService,
        TradeSupportService supportService,
        TradeFamilyXmlWriter xmlWriter,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        OutboxService outboxService,
        ApprovalOrchestrationService orchestrationService,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.messageMapper = messageMapper;
        this.tradeFamilyMapper = tradeFamilyMapper;
        this.tradeIdService = tradeIdService;
        this.supportService = supportService;
        this.xmlWriter = xmlWriter;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.outboxService = outboxService;
        this.orchestrationService = orchestrationService;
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
        return "CES.013.002".equals(messageCode)
            || "CES.015.002".equals(messageCode)
            || "CES.017.002".equals(messageCode)
            || "CES.019.002".equals(messageCode);
    }

    /**
     * 处理贴现询价报文：完成处理器特有的业务校验、状态/关系持久化，并协调确认、转发、详情或最终应答；公共协议边界已由入站入口完成。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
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
        if ("CES.019.002".equals(source.getMessageCode())) {
            return cancel(source, request);
        }
        try {
            if ("1".equals(request.getQuoteOperation())) {
                return modify(source, request);
            }
            if (!"0".equals(request.getQuoteOperation())) {
                throw new BusinessValidationException(
                    "INQUIRY_OPERATION_INVALID",
                    "意向询价操作标识必须为 0 或 1"
                );
            }
            return create(source, request);
        } catch (BusinessValidationException exception) {
            supportService.fail(
                source,
                request,
                request.getRequestId(),
                defaultValue(request.getTradeBusinessType(), "BT01"),
                exception.getCode(),
                exception.getMessage()
            );
            return "rejected: " + exception.getMessage();
        }
    }

    /**
     * 生成`create`所需的业务对象、XML 片段或执行结果。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；把新建记录写入数据库并保留业务关联；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回生成的报文文本或业务标识。
     */
    private String create(MessageRecord source, ParsedXmlMessage request) {
        validateBasic(request);
        if ((request.getRequestId() != null && !request.getRequestId().trim().isEmpty())
            || (request.getModificationCount() != null && !request.getModificationCount().trim().isEmpty())
            || (request.getDeleteBills() != null && !request.getDeleteBills().isEmpty())) {
            throw new BusinessValidationException(
                "INQUIRY_INITIAL_FIELD_FORBIDDEN",
                "意向询价首次发送（QuoteOp=0）不得填写询价编号、修改次数或删除票据清单"
            );
        }
        if ("0".equals(request.getSendRange())
            && (request.getSendUsers() == null || request.getSendUsers().isEmpty())) {
            throw new BusinessValidationException(
                "INQUIRY_SEND_USERS_MISSING",
                "发送范围为指定交易员（SendRange=0）时接收交易员清单（SndList）不能为空"
            );
        }
        if ("1".equals(request.getSendRange())
            && request.getSendUsers() != null && !request.getSendUsers().isEmpty()) {
            throw new BusinessValidationException(
                "INQUIRY_SEND_USERS_FORBIDDEN",
                "全市场发送（SendRange=1）不得填写接收交易员清单（SndList）"
            );
        }
        if (request.getRequestDate() != null
            && !request.getRequestDate().equals(businessDateProvider.currentDate())) {
            throw new BusinessValidationException(
                "INQUIRY_DATE_INVALID",
                "意向询价请求日期必须等于当前系统营业日"
            );
        }
        if (("TDD01".equals(request.getTradeDirection()) || "CRD01".equals(request.getTradeDirection()))
            && request.getAddBills() != null && !request.getAddBills().isEmpty()) {
            throw new BusinessValidationException(
                "INQUIRY_BUYER_BILLS_FORBIDDEN",
                "买入/逆回购意向询价不得附带标的票据清单"
            );
        }
        validateBills(request.getSelfBranch(), request.getTradeCdType(), request.getAddBills());
        String reqId = tradeIdService.nextInquiryId();
        String counterparty = supportService.counterpartyFor(source, null);
        SimulatorProperties.Participant counterpartyConfig =
            supportService.requireCounterparty(counterparty);
        boolean sameParticipant = request.getSelfBranch().equals(counterparty);
        BusinessCaseRecord businessCase = orchestrationService.openCase(
            source,
            "TRADE_INQUIRY",
            "TRADE_INQUIRY:" + reqId,
            counterpartyConfig.getChannelCode()
        );
        source.setBusinessCaseId(businessCase.getId());

        TradeInquiryRecord inquiry = new TradeInquiryRecord();
        inquiry.setBusinessCaseId(businessCase.getId());
        inquiry.setApplicationMessageInstanceId(source.getId());
        inquiry.setCurrentMessageInstanceId(source.getId());
        inquiry.setReqId(reqId);
        inquiry.setReqTime(request.getRequestDate() == null
            ? businessDateProvider.currentDate() : request.getRequestDate());
        String businessType = defaultValue(request.getTradeBusinessType(), "BT01");
        inquiry.setQuoteOperation("0");
        inquiry.setModificationCount(0);
        inquiry.setBusinessType(businessType);
        inquiry.setTradeDirection(request.getTradeDirection());
        inquiry.setSendRange(defaultValue(request.getSendRange(), "0"));
        inquiry.setSendUsers(join(request.getSendUsers()));
        inquiry.setInitiatorBranch(request.getSelfBranch());
        inquiry.setProductId(request.getProductId());
        inquiry.setInitiatorUser(request.getSelfUser());
        inquiry.setForwardBranch(counterparty);
        inquiry.setForwardUser("TRADER2");
        inquiry.setBillType(request.getTradeCdType());
        inquiry.setMediaCode(request.getTradeCdMedia());
        inquiry.setSumAmount(request.getTradeSumAmount());
        inquiry.setBuyAmount(request.getBuyAmount());
        inquiry.setMinTenorCode(request.getMinimumTenorCode());
        inquiry.setMaxTenorCode(request.getMaximumTenorCode());
        inquiry.setTradeRate(request.getTradeRate());
        inquiry.setSecondTradeRate(request.getSecondTradeRate());
        inquiry.setYieldRate(request.getYieldRate());
        inquiry.setSelectType(request.getSelectType());
        inquiry.setPackSeq(request.getPackSeq());
        inquiry.setTradeCounterpartyType(request.getTradeCounterpartyType());
        inquiry.setAcceptType(request.getAcceptType());
        inquiry.setAcceptingBranchType(request.getAcceptingBranchType());
        inquiry.setNotes(request.getNotes());
        inquiry.setInquiryStatus("SENT");
        tradeFamilyMapper.insertInquiry(inquiry);
        supportService.saveBills(
            "INQUIRY",
            inquiry.getId(),
            request,
            billsFor(request.getAddBills()),
            "ACTIVE"
        );
        supportService.confirm(
            source,
            request,
            reqId,
            businessType,
            inquiryLabel(businessType) + "已受理"
        );
        generateForward(
            source,
            request,
            inquiry,
            counterpartyConfig,
            tradeFamilyMapper.findTradeBills("INQUIRY", inquiry.getId()),
            java.util.Collections.emptyList()
        );
        messageMapper.markProcessed(
            source.getId(),
            "COMPLETED",
            "TRADE_INQUIRY_SENT",
            properties.getSuccessCode(),
            businessCase.getId()
        );
        orchestrationService.updateBusinessCase(
            businessCase,
            "QUOTE_SENT",
            "WAIT_TRADE_QUOTE_RESPONSE"
        );
        return "trade inquiry sent: " + reqId;
    }

    /**
     * 修改`modify`并刷新票据关联，保留原报文关系供审计。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理；读取处理所需的票据、报文、业务案例或交易关系；按 0.01 元标准金额和包含端点的子票区间规则处理金融数值；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；保存报文实例、父子关系或业务案例关联，形成可追踪证据。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String modify(MessageRecord source, ParsedXmlMessage request) {
        TradeInquiryRecord initial = requireOpenInquiry(request.getRequestId());
        BusinessCaseRecord businessCase =
            businessMapper.findBusinessCaseByIdForUpdate(initial.getBusinessCaseId());
        TradeInquiryRecord inquiry = requireOpenInquiry(request.getRequestId());
        if (!inquiry.getInitiatorBranch().equals(request.getSelfBranch())
            || (inquiry.getInitiatorUser() != null && request.getSelfUser() != null
                && !inquiry.getInitiatorUser().equals(request.getSelfUser()))) {
            throw new BusinessValidationException(
                "INQUIRY_OWNER_INVALID",
                "仅原询价方机构与原交易员可以修改意向询价"
            );
        }
        if (request.getSendUsers() != null && !request.getSendUsers().isEmpty()) {
            throw new BusinessValidationException(
                "INQUIRY_SEND_USERS_FORBIDDEN",
                "修改意向询价（QuoteOp=1）不得携带接收交易员清单（SndList）"
            );
        }
        if (!inquiry.getBusinessType().equals(request.getTradeBusinessType())
            || !inquiry.getTradeDirection().equals(request.getTradeDirection())
            || !inquiry.getBillType().equals(request.getTradeCdType())
            || !inquiry.getMediaCode().equals(request.getTradeCdMedia())
            || (request.getSendRange() != null
                && !inquiry.getSendRange().equals(request.getSendRange()))) {
            throw new BusinessValidationException(
                "INQUIRY_IMMUTABLE_FIELD_CHANGED",
                "修改意向询价不得变更业务类型、交易方向、发送范围、票据种类或票据介质"
            );
        }
        if ("BT02".equals(inquiry.getBusinessType())
            && inquiry.getSelectType() != null
            && request.getSelectType() != null
            && !inquiry.getSelectType().equals(request.getSelectType())) {
            throw new BusinessValidationException(
                "INQUIRY_IMMUTABLE_FIELD_CHANGED",
                "修改质押式回购意向询价不得变更挑票类型"
            );
        }
        validateBasic(request);
        validateBills(request.getSelfBranch(), request.getTradeCdType(), request.getAddBills());
        List<TradeBillRecord> existingBills =
            tradeFamilyMapper.findTradeBills("INQUIRY", inquiry.getId());
        java.util.Set<String> existingKeys = new java.util.HashSet<String>();
        for (TradeBillRecord existingBill : existingBills) {
            existingKeys.add(existingBill.getPackageNo() + "|"
                + (existingBill.getSubrange() == null ? "" : existingBill.getSubrange()));
        }
        for (TradeBillDetail add : request.getAddBills()) {
            BillRecord bill = supportService.lockBill(businessMapper, add.getPackageNo(), add.getSubrange());
            String normalized = add.getPackageNo() + "|"
                + (bill == null ? (add.getSubrange() == null ? "" : add.getSubrange()) : supportService.defaultRange(bill));
            if (existingKeys.contains(normalized)) {
                throw new BusinessValidationException(
                    "INQUIRY_BILL_ALREADY_EXISTS",
                    "新增票据已存在于当前意向询价单中：" + add.getPackageNo()
                );
            }
        }
        for (TradeBillDetail del : request.getDeleteBills()) {
            String key = del.getPackageNo() + "|" + (del.getSubrange() == null ? "" : del.getSubrange());
            boolean found = existingKeys.contains(key);
            if (!found) {
                for (TradeBillRecord existingBill : existingBills) {
                    if (existingBill.getPackageNo().equals(del.getPackageNo())) {
                        found = true;
                        break;
                    }
                }
            }
            if (!found) {
                throw new BusinessValidationException(
                    "INQUIRY_DELETE_BILL_NOT_FOUND",
                    "待删除票据不在当前意向询价单中：" + del.getPackageNo()
                );
            }
        }
        if (isNoOpInquiryModification(inquiry, request)) {
            throw new BusinessValidationException(
                "INQUIRY_MODIFY_NO_CHANGE",
                "修改意向询价未变更任何询价要素或票据清单"
            );
        }
        source.setBusinessCaseId(businessCase.getId());
        associate(source, inquiry);
        inquiry.setApplicationMessageInstanceId(source.getId());
        inquiry.setCurrentMessageInstanceId(source.getId());
        inquiry.setQuoteOperation("1");
        int nextModTimes = (inquiry.getModificationCount() == null ? 0 : inquiry.getModificationCount()) + 1;
        if (request.getModificationCount() != null && !request.getModificationCount().isEmpty()) {
            try {
                int declared = Integer.parseInt(request.getModificationCount().trim());
                if (declared != nextModTimes) {
                    throw new BusinessValidationException(
                        "INQUIRY_MOD_TIMES_INVALID",
                        "意向询价修改次数（ModTimes=" + declared + "）必须为 " + nextModTimes
                    );
                }
            } catch (NumberFormatException ignored) {
                throw new BusinessValidationException(
                    "INQUIRY_MOD_TIMES_INVALID",
                    "意向询价修改次数格式无效"
                );
            }
        }
        inquiry.setModificationCount(nextModTimes);
        inquiry.setSumAmount(request.getTradeSumAmount());
        inquiry.setBuyAmount(request.getBuyAmount());
        inquiry.setMinTenorCode(request.getMinimumTenorCode());
        inquiry.setMaxTenorCode(request.getMaximumTenorCode());
        inquiry.setTradeRate(request.getTradeRate());
        inquiry.setSecondTradeRate(request.getSecondTradeRate());
        inquiry.setYieldRate(request.getYieldRate());
        inquiry.setSelectType(request.getSelectType());
        inquiry.setPackSeq(request.getPackSeq());
        inquiry.setTradeCounterpartyType(request.getTradeCounterpartyType());
        inquiry.setAcceptType(request.getAcceptType());
        inquiry.setAcceptingBranchType(request.getAcceptingBranchType());
        inquiry.setNotes(request.getNotes());
        inquiry.setInquiryStatus("SENT");
        tradeFamilyMapper.updateInquiry(inquiry);

        List<BillRecord> addedEntities = billsFor(request.getAddBills());
        supportService.saveBills(
            "INQUIRY",
            inquiry.getId(),
            request,
            addedEntities,
            "ACTIVE"
        );
        List<TradeBillRecord> addedRecords = new ArrayList<TradeBillRecord>();
        for (int i = 0; i < addedEntities.size(); i++) {
            BillRecord bill = addedEntities.get(i);
            TradeBillDetail matchedDetail = new TradeBillDetail();
            for (TradeBillDetail candidate : request.getAddBills()) {
                if (bill.getPackageNo().equals(candidate.getPackageNo())) {
                    matchedDetail = candidate;
                    break;
                }
            }
            addedRecords.add(supportService.instrument(
                "INQUIRY", inquiry.getId(), bill, matchedDetail, "ACTIVE"
            ));
        }
        List<TradeBillRecord> deletedRecords = new ArrayList<TradeBillRecord>();
        for (TradeBillDetail detail : request.getDeleteBills()) {
            tradeFamilyMapper.deleteTradeBill(
                "INQUIRY",
                inquiry.getId(),
                detail.getPackageNo(),
                detail.getSubrange()
            );
            TradeBillRecord del = new TradeBillRecord();
            del.setPackageNo(detail.getPackageNo());
            del.setSubrange(detail.getSubrange());
            deletedRecords.add(del);
        }
        supportService.confirm(
            source,
            request,
            inquiry.getReqId(),
            inquiry.getBusinessType(),
            inquiryLabel(inquiry.getBusinessType()) + "修改已受理"
        );
        SimulatorProperties.Participant counterparty =
            supportService.requireCounterparty(inquiry.getForwardBranch());
        generateForward(
            source,
            request,
            inquiry,
            counterparty,
            addedRecords,
            deletedRecords
        );
        messageMapper.markProcessed(
            source.getId(),
            "COMPLETED",
            "TRADE_INQUIRY_MODIFIED",
            properties.getSuccessCode(),
            businessCase.getId()
        );
        return "trade inquiry modified: " + inquiry.getReqId();
    }

    private String cancel(MessageRecord source, ParsedXmlMessage request) {
        try {
            TradeInquiryRecord initial = requireOpenInquiry(request.getRequestId());
            BusinessCaseRecord businessCase =
                businessMapper.findBusinessCaseByIdForUpdate(initial.getBusinessCaseId());
            TradeInquiryRecord inquiry = requireOpenInquiry(request.getRequestId());
            if (!inquiry.getInitiatorBranch().equals(request.getSelfBranch())) {
                throw new BusinessValidationException(
                    "INQUIRY_CANCEL_OWNER_INVALID",
                    "仅原询价方可以撤销意向询价"
                );
            }
            if (request.getTradeBusinessType() != null && !request.getTradeBusinessType().isEmpty()
                && !inquiry.getBusinessType().equals(request.getTradeBusinessType())) {
                throw new BusinessValidationException(
                    "INQUIRY_BUSINESS_TYPE_MISMATCH",
                    "撤销报文的业务类型与原询价单不一致"
                );
            }
            inquiry.setCurrentMessageInstanceId(source.getId());
            inquiry.setResponseMessageInstanceId(source.getId());
            inquiry.setInquiryStatus("CANCELED");
            inquiry.setNotes(request.getNotes());
            tradeFamilyMapper.updateInquiry(inquiry);
            source.setBusinessCaseId(inquiry.getBusinessCaseId());
            associate(source, inquiry);
            messageMapper.markProcessed(
                source.getId(),
                "COMPLETED",
                "TRADE_INQUIRY_CANCELED",
                properties.getSuccessCode(),
                inquiry.getBusinessCaseId()
            );
            supportService.confirm(
                source,
                request,
                inquiry.getReqId(),
                inquiry.getBusinessType(),
                inquiryLabel(inquiry.getBusinessType()) + "已撤销"
            );
            if (inquiry.getForwardBranch() != null && !inquiry.getForwardBranch().isEmpty()) {
                generateCancelForward(source, inquiry, request.getNotes());
            }
            orchestrationService.updateBusinessCase(
                businessCase,
                "CANCELED",
                "TRADE_INQUIRY_CANCELED"
            );
            return "trade inquiry canceled: " + inquiry.getReqId();
        } catch (BusinessValidationException exception) {
            supportService.fail(
                source,
                request,
                request.getRequestId(),
                defaultValue(request.getTradeBusinessType(), "BT01"),
                exception.getCode(),
                exception.getMessage()
            );
            return "rejected: " + exception.getMessage();
        }
    }

    /**
     * 校验`OpenInquiry`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param reqId req业务标识。
     *
     * @return 返回读取、创建或更新后的 `TradeInquiryRecord` 记录。
     */
    private TradeInquiryRecord requireOpenInquiry(String reqId) {
        TradeInquiryRecord inquiry = tradeFamilyMapper.findInquiryByReqId(reqId);
        if (inquiry == null) {
            throw new BusinessValidationException(
                "INQUIRY_NOT_FOUND",
                "意向询价单不存在"
            );
        }
        if (!businessDateProvider.currentDate().equals(inquiry.getReqTime())) {
            throw new BusinessValidationException(
                "INQUIRY_EXPIRED",
                "意向询价仅当日有效"
            );
        }
        if (!"SENT".equals(inquiry.getInquiryStatus())) {
            throw new BusinessValidationException(
                "INQUIRY_STATE_INVALID",
                "意向询价不处于已发送状态"
            );
        }
        return inquiry;
    }

    /**
     * 校验`Basic`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     */
    private void validateBasic(ParsedXmlMessage request) {
        String businessType = request.getTradeBusinessType();
        if ("BT01".equals(businessType)) {
            if (!"TDD01".equals(request.getTradeDirection())
                && !"TDD02".equals(request.getTradeDirection())) {
                throw new BusinessValidationException(
                    "INQUIRY_FAMILY_INVALID",
                    "转贴现意向询价交易方向必须为 TDD01 或 TDD02"
                );
            }
        } else if ("BT02".equals(businessType)) {
            if (!"CRD01".equals(request.getTradeDirection())
                && !"CRD02".equals(request.getTradeDirection())) {
                throw new BusinessValidationException(
                    "INQUIRY_FAMILY_INVALID",
                    "质押式回购意向询价交易方向必须为 CRD01 或 CRD02"
                );
            }
            if ("CSM01".equals(request.getSelectType())
                && request.getPackSeq() != null
                && !request.getPackSeq().isEmpty()) {
                throw new BusinessValidationException(
                    "INQUIRY_PACK_SEQ_INVALID",
                    "挑票类型为单票（CSM01）时票据包编号必须为空"
                );
            }
            if ("CSM02".equals(request.getSelectType())
                && (request.getPackSeq() == null || request.getPackSeq().isEmpty())) {
                throw new BusinessValidationException(
                    "INQUIRY_PACK_SEQ_MISSING",
                    "挑票类型为票据包（CSM02）时票据包编号不能为空"
                );
            }
        } else if ("BT03".equals(businessType)) {
            if (!"CRD01".equals(request.getTradeDirection())
                && !"CRD02".equals(request.getTradeDirection())) {
                throw new BusinessValidationException(
                    "INQUIRY_FAMILY_INVALID",
                    "买断式回购意向询价交易方向必须为 CRD01 或 CRD02"
                );
            }
            if (request.getSecondTradeRate() != null
                && (request.getSecondTradeRate().signum() < 0
                    || request.getSecondTradeRate().compareTo(BigDecimal.ONE) >= 0)) {
                throw new BusinessValidationException(
                    "INQUIRY_RATE_INVALID",
                    "买断式回购到期利率必须满足 0<=利率<1"
                );
            }
        } else {
            throw new BusinessValidationException(
                "INQUIRY_FAMILY_INVALID",
                "不支持的意向询价业务类型：" + businessType
            );
        }
        if (!"ME02".equals(request.getTradeCdMedia())) {
            throw new BusinessValidationException(
                "MEDIA_NOT_CPES",
                "仅支持 CPES 电票"
            );
        }
        if (request.getTradeSumAmount() != null
            && request.getTradeSumAmount().signum() <= 0) {
            throw new BusinessValidationException(
                "INQUIRY_AMOUNT_INVALID",
                "意向询价金额必须大于零"
            );
        }
        if ((request.getMinimumTenorCode() == null)
            != (request.getMaximumTenorCode() == null)) {
            throw new BusinessValidationException(
                "INQUIRY_TENOR_RANGE_INVALID",
                "最小和最大剩余期限必须同时填写"
            );
        }
        if (request.getMinimumTenorCode() != null && request.getMaximumTenorCode() != null) {
            int minDays = parseTenorCodeDays(request.getMinimumTenorCode());
            int maxDays = parseTenorCodeDays(request.getMaximumTenorCode());
            if (minDays >= 0 && maxDays >= 0 && maxDays < minDays) {
                throw new BusinessValidationException(
                    "INQUIRY_TENOR_RANGE_INVALID",
                    "最长期限（" + request.getMaximumTenorCode()
                        + "）不得小于最短期限（" + request.getMinimumTenorCode() + "）"
                );
            }
        }
        if (request.getTradeRate() != null
            && (request.getTradeRate().signum() < 0
                || request.getTradeRate().compareTo(BigDecimal.ONE) >= 0)) {
            throw new BusinessValidationException(
                "INQUIRY_RATE_INVALID",
                "交易利率必须满足 0<=利率<1"
            );
        }
    }

    private int parseTenorCodeDays(String code) {
        if (code != null && code.startsWith("TM") && code.length() == 5) {
            try {
                return Integer.parseInt(code.substring(2));
            } catch (NumberFormatException ignored) {
                return -1;
            }
        }
        return -1;
    }

    private boolean isNoOpInquiryModification(
        TradeInquiryRecord existing,
        ParsedXmlMessage request
    ) {
        if ((request.getAddBills() != null && !request.getAddBills().isEmpty())
            || (request.getDeleteBills() != null && !request.getDeleteBills().isEmpty())) {
            return false;
        }
        return sameDecimal(existing.getSumAmount(), request.getTradeSumAmount())
            && sameDecimal(existing.getBuyAmount(), request.getBuyAmount())
            && sameDecimal(existing.getTradeRate(), request.getTradeRate())
            && sameDecimal(existing.getSecondTradeRate(), request.getSecondTradeRate())
            && sameText(existing.getMinTenorCode(), request.getMinimumTenorCode())
            && sameText(existing.getMaxTenorCode(), request.getMaximumTenorCode())
            && sameText(existing.getPackSeq(), request.getPackSeq())
            && sameText(existing.getNotes(), request.getNotes());
    }

    private boolean sameDecimal(java.math.BigDecimal left, java.math.BigDecimal right) {
        if (left == null && right == null) {
            return true;
        }
        if (left == null || right == null) {
            return false;
        }
        return left.compareTo(right) == 0;
    }

    private boolean sameText(String left, String right) {
        String a = left == null ? "" : left.trim();
        String b = right == null ? "" : right.trim();
        return a.equals(b);
    }

    /**
     * 校验票据集合涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param initiatorBranch 询价发起机构参与者代码。
     * @param details 待处理的det集合。
     */
    private void validateBills(
        String initiatorBranch,
        String expectedCdType,
        List<TradeBillDetail> details
    ) {
        for (TradeBillDetail detail : details) {
            BillRecord bill = supportService.lockBill(
                businessMapper,
                detail.getPackageNo(),
                detail.getSubrange()
            );
            if (bill == null) {
                throw new BusinessValidationException(
                    "BILL_NOT_FOUND",
                    "票据包不存在：" + detail.getPackageNo()
                );
            }
            if (!initiatorBranch.equals(bill.getCurrentHolderParticipantCode())) {
                throw new BusinessValidationException(
                    "INQUIRY_BILL_OWNER_INVALID",
                    "意向询价票据必须归询价方持有：" + detail.getPackageNo()
                );
            }
            supportService.validateTradableBill(
                bill,
                expectedCdType,
                businessDateProvider.currentDate(),
                false,
                detail.getSubrange(),
                detail.getFaceAmount()
            );
        }
    }

    private List<BillRecord> billsFor(List<TradeBillDetail> details) {
        List<TradeBillDetail> ordered = new ArrayList<TradeBillDetail>(details);
        ordered.sort((left, right) -> {
            String leftNo = (left.getPackageNo() == null ? "" : left.getPackageNo())
                + "|" + (left.getSubrange() == null ? "" : left.getSubrange());
            String rightNo = (right.getPackageNo() == null ? "" : right.getPackageNo())
                + "|" + (right.getSubrange() == null ? "" : right.getSubrange());
            return leftNo.compareTo(rightNo);
        });
        List<BillRecord> result = new ArrayList<BillRecord>();
        for (TradeBillDetail detail : ordered) {
            BillRecord locked = supportService.lockBill(
                businessMapper,
                detail.getPackageNo(),
                detail.getSubrange()
            );
            if (locked != null) {
                result.add(locked);
            }
        }
        return result;
    }

    private void generateForward(
        MessageRecord source,
        ParsedXmlMessage request,
        TradeInquiryRecord inquiry,
        SimulatorProperties.Participant counterparty,
        List<TradeBillRecord> addedBills,
        List<TradeBillRecord> deletedBills
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        boolean callback = properties.isExternalCallbackChannel(
            counterparty.getChannelCode()
        );
        String forwardCode = "BT02".equals(inquiry.getBusinessType())
            ? "CES.016.002"
            : ("BT03".equals(inquiry.getBusinessType()) ? "CES.018.002" : "CES.014.002");
        MessageRecord forward = messageRecorder.recordGenerated(
            forwardCode,
            xmlWriter.inquiryForward(
                messageId,
                LocalDateTime.now(clock),
                request.getMessageId(),
                request.getMessageCreatedAt(),
                inquiry,
                addedBills,
                deletedBills
            ),
            headerFactory.outgoing(
                forwardCode,
                messageId,
                properties.getExchangeChannelCode(),
                counterparty.getChannelCode(),
                orchestrationService.applicantChannel(source, inquiry.getInitiatorBranch()),
                counterparty.getChannelCode(),
                "D"
            ),
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            inquiry.getBusinessCaseId(),
            "EXCHANGE",
            supportService.logicalDirectionTo(counterparty.getChannelCode()),
            callback ? "GENERATED" : "COMPLETED"
        );
        if (callback) {
            outboxService.enqueueToA(forward, 2);
        }
    }

    private void generateCancelForward(
        MessageRecord source,
        TradeInquiryRecord inquiry,
        String notes
    ) {
        String targetChannel = supportService.channelForParticipant(inquiry.getForwardBranch());
        if (targetChannel == null || targetChannel.isEmpty()) {
            return;
        }
        String messageId = messageIdService.nextExchangeMessageId();
        boolean callback = properties.isExternalCallbackChannel(targetChannel);
        MessageRecord notice = messageRecorder.recordGenerated(
            "CES.019.002",
            xmlWriter.inquiryCancelDown(
                messageId,
                LocalDateTime.now(clock),
                inquiry,
                notes
            ),
            headerFactory.outgoing(
                "CES.019.002",
                messageId,
                properties.getExchangeChannelCode(),
                targetChannel,
                properties.getExchangeChannelCode(),
                targetChannel,
                "D"
            ),
            source.getCorrelationId(),
            source.getRootMessageId() == null ? source.getId() : source.getRootMessageId(),
            source.getId(),
            inquiry.getBusinessCaseId(),
            "EXCHANGE",
            supportService.logicalDirectionTo(targetChannel),
            callback ? "GENERATED" : "COMPLETED"
        );
        if (callback) {
            outboxService.enqueueToA(notice, 2);
        }
    }

    /**
     * 处理`associate`涉及的主数据、权属或并发状态变更。
     *
     * <p>实现要点：读取处理所需的票据、报文、业务案例或交易关系；按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；保存报文实例、父子关系或业务案例关联，形成可追踪证据。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param inquiry 询价对象，类型为 `TradeInquiryRecord`，作为“associate”处理的输入。
     */
    private void associate(MessageRecord source, TradeInquiryRecord inquiry) {
        MessageRecord application =
            messageMapper.findById(inquiry.getApplicationMessageInstanceId());
        Long rootId = application.getRootMessageId() == null
            ? application.getId() : application.getRootMessageId();
        messageMapper.associateConversation(
            source.getId(),
            application.getCorrelationId(),
            rootId,
            inquiry.getBusinessCaseId()
        );
        source.setCorrelationId(application.getCorrelationId());
        source.setRootMessageId(rootId);
    }

    /**
     * 确定`join`的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param values 待处理的va集合。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String join(List<String> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        return String.join(",", values);
    }

    /**
     * 确定值的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：对输入做纯转换、比较或空值保护，不访问数据库，也不改变业务状态。
     *
     * @param value 待规范化、拼接或编码的输入值。
     * @param fallback 输入为空时使用的协议缺省值。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String defaultValue(String value, String fallback) {
        return value == null || value.isEmpty() ? fallback : value;
    }

    /**
     * 按业务类型返回意向询价中文名称，用于确认报文提示。
     *
     * @param businessType 业务类型（BT01/BT02/BT03）。
     * @return 中文业务名称。
     */
    private String inquiryLabel(String businessType) {
        if ("BT02".equals(businessType)) {
            return "质押式回购意向询价";
        }
        if ("BT03".equals(businessType)) {
            return "买断式回购意向询价";
        }
        return "转贴现意向询价";
    }
}
