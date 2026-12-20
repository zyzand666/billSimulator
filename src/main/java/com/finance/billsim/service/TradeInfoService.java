package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.config.TradeBackgroundPolicy;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.EndorsementRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.TradeAttachmentRecord;
import com.finance.billsim.domain.TradeContractRecord;
import com.finance.billsim.domain.TradeInfoExtensionRecord;
import com.finance.billsim.domain.TradeInfoRecord;
import com.finance.billsim.domain.TradeInvoiceRecord;
import com.finance.billsim.domain.TradeOtherVoucherRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.TradeInfoMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.ParticipantReference;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import com.finance.billsim.protocol.TradeContractInfo;
import com.finance.billsim.protocol.TradeInvoiceInfo;
import com.finance.billsim.protocol.TradeOtherVoucherInfo;
import com.finance.billsim.protocol.TransportHeader;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 贸易信息登记（CIM.031.001）。
 *
 * <p><b>职责契约：</b>按票据行为四元键（包号、子票区间、票据行为、行为流水号）
 * 维护贸易信息汇总、合同、发票、其他凭证、附件和扩展属性；成功返回 CIM.001.002，
 * 不产生转发报文。
 * <p><b>关键不变量：</b>同一票据行为最多一条有效记录；校验强度由
 * {@link TradeBackgroundPolicy} 的三档模式决定（默认最松），但票据存在、行为与
 * 登记类型取值、四元键冲突始终校验；重复消息不得重复登记。
 */
@Service
public class TradeInfoService implements MessageHandler {
    private static final String BB01 = "BB01";
    private static final String BB02 = "BB02";
    private static final String OT01 = "OT01";
    private static final String OT02 = "OT02";
    private static final String OT03 = "OT03";
    private static final String OT04 = "OT04";
    private static final String ACTIVE = "ACTIVE";
    private static final String DELETED = "DELETED";
    private static final String DOC_CONTRACT = "CONTRACT";
    private static final String DOC_INVOICE = "INVOICE";
    private static final String DOC_OTHER = "OTHER";
    private static final String PARTY_DIRECT = "D";
    private static final String PARTY_INDIRECT = "N";
    private static final String ROOT_SUBRANGE = "0";
    private static final String ROOT_SEQUENCE = "0";
    private static final int MAX_SEQUENCE = 99999;
    private static final String SEQ_TRADE_INFO_ID = "TRADE_INFO_ID";
    private static final String SEQ_CONTRACT_ID = "TRADE_INFO_CONTRACT_ID";
    private static final String SEQ_INVOICE_ID = "TRADE_INFO_INVOICE_ID";
    private static final String SEQ_VOUCHER_ID = "TRADE_INFO_OTHER_VOUCHER_ID";
    private static final String SEQ_ATTACHMENT_ID = "TRADE_INFO_ATTACHMENT_ID";
    private static final String SEQ_EXTENSION_ID = "TRADE_INFO_EXTENSION_ID";

    private final BusinessMapper businessMapper;
    private final TradeInfoMapper tradeInfoMapper;
    private final MessageMapper messageMapper;
    private final MessageRecorder messageRecorder;
    private final MessageIdService messageIdService;
    private final SequenceSource sequenceSource;
    private final TransportHeaderFactory headerFactory;
    private final SimulatorXmlWriter xmlWriter;
    private final OutboxService outboxService;
    private final BusinessEntityEligibilityService eligibilityService;
    private final BusinessDateProvider businessDateProvider;
    private final TradeBackgroundPolicy tradeBackgroundPolicy;
    private final SimulatorProperties properties;
    private final Clock clock;
    private volatile boolean sequencesCalibrated;
    private final Object sequenceCalibrationLock = new Object();

    /**
     * 构造贸易信息登记处理器。
     *
     * @param businessMapper 票据与背书查询。
     * @param tradeInfoMapper 贸易信息及明细持久化。
     * @param messageMapper 报文实例查询。
     * @param messageRecorder 报文留痕。
     * @param messageIdService 票交所报文编号生成。
     * @param sequenceSource 独立序列号分配器，用于无锁冲突生成主键。
     * @param headerFactory 下行传输头构造。
     * @param xmlWriter 通用确认报文生成。
     * @param outboxService 下行任务登记。
     * @param eligibilityService 同一法人主体判断。
     * @param businessDateProvider 票交所业务日期。
     * @param tradeBackgroundPolicy 贸易背景校验强度参数。
     * @param properties 仿真配置。
     * @param clock 统一业务时钟。
     */
    public TradeInfoService(
        BusinessMapper businessMapper,
        TradeInfoMapper tradeInfoMapper,
        MessageMapper messageMapper,
        MessageRecorder messageRecorder,
        MessageIdService messageIdService,
        SequenceSource sequenceSource,
        TransportHeaderFactory headerFactory,
        SimulatorXmlWriter xmlWriter,
        OutboxService outboxService,
        BusinessEntityEligibilityService eligibilityService,
        BusinessDateProvider businessDateProvider,
        TradeBackgroundPolicy tradeBackgroundPolicy,
        SimulatorProperties properties,
        Clock clock
    ) {
        this.businessMapper = businessMapper;
        this.tradeInfoMapper = tradeInfoMapper;
        this.messageMapper = messageMapper;
        this.messageRecorder = messageRecorder;
        this.messageIdService = messageIdService;
        this.sequenceSource = sequenceSource;
        this.headerFactory = headerFactory;
        this.xmlWriter = xmlWriter;
        this.outboxService = outboxService;
        this.eligibilityService = eligibilityService;
        this.businessDateProvider = businessDateProvider;
        this.tradeBackgroundPolicy = tradeBackgroundPolicy;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 判断是否支持 CIM.031.001。
     *
     * @param messageCode 报文编号。
     * @return 支持时返回 true。
     */
    @Override
    public boolean supports(String messageCode) {
        return "CIM.031.001".equals(messageCode);
    }

    /**
     * 处理贸易信息登记。
     *
     * @param source 已留痕报文。
     * @param request 已解析字段。
     * @param originalMessageCode 原报文编号。
     * @return 返回处理结果说明。
     */
    @Override
    @Transactional
    public String handle(
        MessageRecord source,
        ParsedXmlMessage request,
        String originalMessageCode
    ) {
        String receiver = orchestrationChannel(source);
        try {
            BillRecord bill = locateBill(request);
            String behavior = trim(request.getTradeBillBehavior());
            String type = trim(request.getTradeRegistrationType());
            validateBillBasics(request, bill, behavior, type);
            // 对目标票据加行锁，串行化同一张票据上的并发贸易信息登记/修改/删除，避免四元键并发冲突。
            BillRecord lockedBill = businessMapper.findBillForUpdateById(bill.getId());
            if (lockedBill != null) {
                bill = lockedBill;
            }
            String subrange = normalizeSubrange(request.getSubrange());
            String sequence = resolveBehaviorSequence(request, bill, behavior);
            if (!tradeBackgroundPolicy.isOff()) {
                validateAmount(request.getTradeAmount(), type);
            }
            if (tradeBackgroundPolicy.isStrict()) {
                validateStrictParties(request, bill, behavior, sequence);
                validateStrictSubrange(bill, behavior, subrange, sequence);
                validateStrictRegistrationDate(request, bill, behavior, sequence);
                validateVerified(request.getTradeVerified(), bill, type);
            }
            TradeInfoRecord record = applyRegistration(
                source,
                request,
                bill,
                behavior,
                type,
                subrange,
                sequence
            );
            generateConfirmation(source, request, receiver, "贸易信息登记成功");
            messageMapper.markProcessed(
                source.getId(),
                "COMPLETED",
                "TRADE_INFO_REGISTERED",
                properties.getSuccessCode(),
                source.getBusinessCaseId()
            );
            return "trade info " + record.getRegistrationType()
                + ": " + record.getId();
        } catch (BusinessValidationException exception) {
            generateFailure(source, request, receiver, exception);
            return "rejected: " + exception.getCode()
                + ": " + exception.getMessage();
        }
    }

    /**
     * 按包号和子票区间定位票据；未提供区间或不可分包时退回按包号取首张。
     */
    private BillRecord locateBill(ParsedXmlMessage request) {
        Long[] range = parseRange(trim(request.getSubrange()));
        BillRecord bill = null;
        if (range != null) {
            bill = businessMapper.findBillByPackageNoAndRange(
                request.getPackageNo(),
                range[0],
                range[1]
            );
        }
        if (bill == null) {
            bill = businessMapper.findBillByPackageNo(request.getPackageNo());
        }
        return bill;
    }

    /**
     * 校验所有模式都执行的结构性规则：票据、介质、行为、登记类型、登记日期和流水号格式。
     */
    private void validateBillBasics(
        ParsedXmlMessage request,
        BillRecord bill,
        String behavior,
        String type
    ) {
        if (bill == null) {
            throw validation("TRADE_INFO_BILL_NOT_FOUND", "贸易信息关联票据不存在");
        }
        if (!"ME02".equals(bill.getMediaCode())) {
            throw validation("TRADE_INFO_MEDIA_INVALID", "贸易信息登记只支持 CPES 电票");
        }
        if (!BB01.equals(behavior) && !BB02.equals(behavior)) {
            throw validation(
                "TRADE_INFO_BEHAVIOR_INVALID",
                "票据行为必须为 BB01 出票或 BB02 背书"
            );
        }
        if (!OT01.equals(type)
            && !OT02.equals(type)
            && !OT03.equals(type)
            && !OT04.equals(type)) {
            throw validation(
                "TRADE_INFO_REGISTRATION_TYPE_INVALID",
                "登记类型必须为 OT01 新增、OT02 修改、OT03 删除或 OT04 补充"
            );
        }
        if (request.getTradeRegistrationDate() == null) {
            throw validation(
                "TRADE_INFO_REGISTRATION_DATE_INVALID",
                "登记日期不能为空"
            );
        }
        String sequence = trim(request.getTradeBillBehaviorSeq());
        if (sequence != null && !sequence.matches("[0-9]{1,5}")) {
            throw validation(
                "TRADE_INFO_BEHAVIOR_SEQ_INVALID",
                "票据行为流水号必须为 1–5 位数字"
            );
        }
    }

    /**
     * 归一化子票区间：空值和非分包票据统一为 0，可分包票据规范为 12 位起止序号。
     */
    private String normalizeSubrange(String value) {
        String trimmed = trim(value);
        if (trimmed == null || ROOT_SUBRANGE.equals(trimmed)) {
            return ROOT_SUBRANGE;
        }
        Long[] range = parseRange(trimmed);
        if (range == null) {
            return trimmed;
        }
        return String.format("%012d,%012d", range[0], range[1]);
    }

    /**
     * 解析票据行为流水号；出票固定为 0，背书未填写时取该票据包内首个未占用的序号。
     */
    private String resolveBehaviorSequence(
        ParsedXmlMessage request,
        BillRecord bill,
        String behavior
    ) {
        if (BB01.equals(behavior)) {
            return ROOT_SEQUENCE;
        }
        String provided = trim(request.getTradeBillBehaviorSeq());
        if (provided != null) {
            return provided;
        }
        List<String> used = tradeInfoMapper.findActiveBehaviorSeqs(
            bill.getPackageNo(),
            BB02
        );
        String regType = request.getRegistrationType();
        if (!OT01.equals(regType)) {
            if (!used.isEmpty()) {
                return used.get(used.size() - 1);
            }
            return "1";
        }
        Set<String> occupied = new HashSet<String>(used);
        int maxCandidate = tradeBackgroundPolicy.isStrict()
            ? Math.max(businessMapper.countAcceptedEndorsements(bill.getPackageNo()), occupied.size() + 1)
            : occupied.size() + 1;
        int limit = Math.min(Math.max(maxCandidate, 1), MAX_SEQUENCE);
        for (int candidate = 1; candidate <= limit; candidate++) {
            String value = String.valueOf(candidate);
            if (occupied.contains(value)) {
                continue;
            }
            if (tradeBackgroundPolicy.isStrict()
                && businessMapper.findAcceptedEndorsementBySequence(
                    bill.getPackageNo(),
                    value
                ) == null) {
                continue;
            }
            return value;
        }
        throw validation(
            "TRADE_INFO_BEHAVIOR_SEQ_INVALID",
            "无法为该票据分配票据行为流水号"
        );
    }

    /**
     * 严格模式：买卖双方必须与出票人或该笔背书的背书人、被背书人一致。
     */
    private void validateStrictParties(
        ParsedXmlMessage request,
        BillRecord bill,
        String behavior,
        String sequence
    ) {
        ParticipantReference buyer = request.getTradeBuyer();
        ParticipantReference seller = request.getTradeSeller();
        ParticipantReference registrant = request.getTradeRegistrant();
        if (buyer == null || seller == null || registrant == null) {
            throw validation(
                "TRADE_INFO_PARTY_MISMATCH",
                "购买方、销售方和登记方信息不能为空"
            );
        }
        if (BB01.equals(behavior)) {
            if (!sameLegalEntity(
                buyer,
                bill.getDrawerChannelCode(),
                bill.getDrawerParticipantIdentifier()
            )) {
                throw validation(
                    "TRADE_INFO_PARTY_MISMATCH",
                    "出票贸易信息的购买方必须与出票人一致"
                );
            }
            if (!sameLegalEntity(
                seller,
                bill.getPayeeChannelCode(),
                bill.getPayeeParticipantIdentifier()
            )) {
                throw validation(
                    "TRADE_INFO_PARTY_MISMATCH",
                    "出票贸易信息的销售方必须与收款人一致"
                );
            }
            return;
        }
        EndorsementRecord endorsement = findEndorsement(bill, sequence);
        if (endorsement == null) {
            throw validation(
                "TRADE_INFO_BEHAVIOR_NOT_FOUND",
                "未找到行为流水号 " + sequence + " 对应的已签收背书"
            );
        }
        if (!sameLegalEntity(
            buyer,
            endorserChannel(endorsement),
            endorsement.getEndorserParticipantIdentifier()
        )) {
            throw validation(
                "TRADE_INFO_PARTY_MISMATCH",
                "背书贸易信息的购买方必须与背书人一致"
            );
        }
        if (!sameLegalEntity(
            seller,
            endorsement.getEndorseeChannelCode(),
            endorsement.getEndorseeParticipantIdentifier()
        )) {
            throw validation(
                "TRADE_INFO_PARTY_MISMATCH",
                "背书贸易信息的销售方必须与被背书人一致"
            );
        }
    }

    /**
     * 严格模式：贸易登记的子票区间必须与票据行为发生时的子票区间一致。
     */
    private void validateStrictSubrange(
        BillRecord bill,
        String behavior,
        String subrange,
        String sequence
    ) {
        if (BB02.equals(behavior)) {
            EndorsementRecord endorsement = findEndorsement(bill, sequence);
            if (endorsement == null) {
                throw validation(
                    "TRADE_INFO_BEHAVIOR_NOT_FOUND",
                    "未找到行为流水号 " + sequence + " 对应的已签收背书"
                );
            }
            String endorsementSubrange = normalizeSubrange(endorsement.getSubrange());
            if (!endorsementSubrange.equals(subrange)) {
                throw validation(
                    "TRADE_INFO_SUBRANGE_MISMATCH",
                    "贸易登记的子票区间必须与背书的子票区间 "
                        + endorsementSubrange
                        + " 一致"
                );
            }
            return;
        }
        BillRecord root = rootBill(bill);
        Long start = root == null ? null : root.getRangeStartNo();
        Long end = root == null ? null : root.getRangeEndNo();
        if (start == null || end == null) {
            if (!ROOT_SUBRANGE.equals(subrange)) {
                throw validation(
                    "TRADE_INFO_SUBRANGE_MISMATCH",
                    "不可分包票据的贸易信息子票区间必须填写 0"
                );
            }
            return;
        }
        String original = String.format("%012d,%012d", start, end);
        if (!original.equals(subrange)) {
            throw validation(
                "TRADE_INFO_SUBRANGE_MISMATCH",
                "出票贸易信息的子票区间必须与出票时的票据区间 "
                    + original
                    + " 一致"
            );
        }
    }

    /**
     * 严格模式：登记日期不得晚于业务日期，也不得早于票据行为发生日期。
     */
    private void validateStrictRegistrationDate(
        ParsedXmlMessage request,
        BillRecord bill,
        String behavior,
        String sequence
    ) {
        LocalDate registrationDate = request.getTradeRegistrationDate();
        if (registrationDate.isAfter(businessDateProvider.currentDate())) {
            throw validation(
                "TRADE_INFO_REGISTRATION_DATE_INVALID",
                "登记日期不能晚于当前票交所业务日期 "
                    + businessDateProvider.currentDate()
            );
        }
        if (BB01.equals(behavior)) {
            if (bill.getIssueDate() != null
                && registrationDate.isBefore(bill.getIssueDate())) {
                throw validation(
                    "TRADE_INFO_REGISTRATION_DATE_INVALID",
                    "出票贸易信息的登记日期不能早于票据出票日 "
                        + bill.getIssueDate()
                );
            }
            return;
        }
        EndorsementRecord endorsement = findEndorsement(bill, sequence);
        LocalDate behaviorDate = endorsementDate(endorsement);
        if (behaviorDate != null && registrationDate.isBefore(behaviorDate)) {
            throw validation(
                "TRADE_INFO_REGISTRATION_DATE_INVALID",
                "背书贸易信息的登记日期不能早于背书申请日 "
                    + behaviorDate
            );
        }
    }

    /**
     * 严格模式：供应链平台票据的贸易信息必须标记为已匹配。
     */
    private void validateVerified(String verified, BillRecord bill, String type) {
        String value = trim(verified);
        if (value != null && !"1".equals(value) && !"0".equals(value)) {
            throw validation(
                "TRADE_INFO_VERIFIED_REQUIRED",
                "供应链信息与票据信息是否匹配只能填写 1 或 0"
            );
        }
        if (!OT03.equals(type)
            && "CS03".equals(bill.getBillSource())
            && !"1".equals(value)) {
            throw validation(
                "TRADE_INFO_VERIFIED_REQUIRED",
                "供应链平台票据的贸易信息必须标记为已匹配"
            );
        }
    }

    /**
     * 标准模式及以上：新增、修改和补充的贸易金额必须大于零。
     */
    private void validateAmount(BigDecimal amount, String type) {
        if (OT03.equals(type)) {
            return;
        }
        if (amount == null || amount.signum() <= 0) {
            throw validation("TRADE_INFO_AMOUNT_INVALID", "贸易总金额必须大于零");
        }
    }

    /**
     * 查询票据行为对应的已签收背书。
     *
     * <p>实现要点：优先按行为流水号精确匹配；历史背书没有流水号时按受理顺序回退，
     * 保证存量数据也能按流水号定位。
     */
    private EndorsementRecord findEndorsement(BillRecord bill, String sequence) {
        if (bill == null || sequence == null) {
            return null;
        }
        EndorsementRecord matched =
            businessMapper.findAcceptedEndorsementBySequence(
                bill.getPackageNo(),
                sequence
            );
        if (matched != null) {
            return matched;
        }
        int index;
        try {
            index = Integer.parseInt(sequence) - 1;
        } catch (NumberFormatException exception) {
            return null;
        }
        List<EndorsementRecord> endorsements =
            businessMapper.findAcceptedEndorsements(bill.getPackageNo());
        if (index < 0 || index >= endorsements.size()) {
            return null;
        }
        return endorsements.get(index);
    }

    /**
     * 找到票据包的原始票据行，用于还原出票时的子票区间。
     */
    private BillRecord rootBill(BillRecord bill) {
        BillRecord current = bill;
        int guard = 0;
        while (current != null
            && current.getParentBillId() != null
            && guard++ < 10) {
            BillRecord parent = businessMapper.findBillById(
                current.getParentBillId()
            );
            if (parent == null) {
                break;
            }
            current = parent;
        }
        return current;
    }

    private LocalDate endorsementDate(EndorsementRecord endorsement) {
        if (endorsement == null
            || endorsement.getApplicationMessageInstanceId() == null) {
            return null;
        }
        MessageRecord application = messageMapper.findById(
            endorsement.getApplicationMessageInstanceId()
        );
        if (application == null) {
            return null;
        }
        LocalDateTime time = application.getReceivedAt() == null
            ? application.getMessageCreatedAt()
            : application.getReceivedAt();
        return time == null ? null : time.toLocalDate();
    }

    /**
     * 取背书申请的发送渠道；背书记录本身不保存背书人渠道。
     */
    private String endorserChannel(EndorsementRecord endorsement) {
        if (endorsement == null
            || endorsement.getApplicationMessageInstanceId() == null) {
            return null;
        }
        MessageRecord application = messageMapper.findById(
            endorsement.getApplicationMessageInstanceId()
        );
        return application == null ? null : application.getSenderChannelCode();
    }

    /**
     * 按登记类型执行新增、修改、删除或补充，并统一更新汇总行。
     */
    private TradeInfoRecord applyRegistration(
        MessageRecord source,
        ParsedXmlMessage request,
        BillRecord bill,
        String behavior,
        String type,
        String subrange,
        String sequence
    ) {
        ensureSequencesCalibrated();
        TradeInfoRecord active = tradeInfoMapper.findActiveByBehaviorKey(
            bill.getPackageNo(),
            subrange,
            behavior,
            sequence
        );
        LocalDateTime now = LocalDateTime.now(clock);
        if (OT01.equals(type)) {
            if (active != null) {
                throw validation(
                    "TRADE_INFO_ALREADY_REGISTERED",
                    "该票据行为已存在有效贸易信息，请使用 OT02 修改或 OT04 补充"
                );
            }
            if (!tradeBackgroundPolicy.isOff()) {
                validateDocumentsForCreate(request);
            }
            TradeInfoRecord latest = tradeInfoMapper.findLatestByBehaviorKey(
                bill.getPackageNo(),
                subrange,
                behavior,
                sequence
            );
            if (latest != null) {
                latest = tradeInfoMapper.findByIdForUpdate(latest.getId());
                if (latest != null && ACTIVE.equals(latest.getRecordStatus())) {
                    throw validation(
                        "TRADE_INFO_ALREADY_REGISTERED",
                        "该票据行为已存在有效贸易信息，请使用 OT02 修改或 OT04 补充"
                    );
                }
            }
            TradeInfoRecord record = latest == null
                ? new TradeInfoRecord()
                : latest;
            if (latest != null) {
                clearDocuments(record.getId());
            }
            fillSummary(record, source, request, bill, false, behavior, type, subrange, sequence);
            record.setRecordStatus(ACTIVE);
            record.setVersionNo(latest == null ? 0L : nextVersion(latest));
            record.setCreatedAt(latest == null ? now : latest.getCreatedAt());
            if (latest == null) {
                record.setId(sequenceSource.next(SEQ_TRADE_INFO_ID));
                tradeInfoMapper.insert(record);
            } else {
                tradeInfoMapper.update(record);
            }
            insertDocuments(record.getId(), request, now);
            applyExtensions(record.getId(), request, now);
            return record;
        }

        if (active == null) {
            throw validation(
                "TRADE_INFO_NOT_FOUND",
                "修改、删除或补充的贸易信息不存在"
            );
        }
        TradeInfoRecord record = tradeInfoMapper.findByIdForUpdate(active.getId());
        if (record == null || !ACTIVE.equals(record.getRecordStatus())) {
            throw validation("TRADE_INFO_NOT_FOUND", "贸易信息不存在");
        }
        if (OT02.equals(type)) {
            if (!tradeBackgroundPolicy.isOff()) {
                validateDocumentsForModify(record.getId(), request);
            }
            updateDocuments(record.getId(), request, now);
        } else if (OT03.equals(type)) {
            if (!tradeBackgroundPolicy.isOff()) {
                validateDocumentsForDelete(record.getId(), request);
            }
            int before = countDocuments(record.getId());
            if (tradeBackgroundPolicy.isStrict()
                && before - documentCount(request) == 0
                && BB01.equals(behavior)
                && collectionCompleted(bill)) {
                throw validation(
                    "TRADE_INFO_DELETE_AFTER_COLLECTION",
                    "提示收票应答后不能删除全部出票贸易信息"
                );
            }
            deleteDocuments(record.getId(), request);
        } else {
            if (!tradeBackgroundPolicy.isOff()) {
                validateDocumentsForSupplement(record.getId(), request);
            }
            insertDocuments(record.getId(), request, now);
        }
        fillSummary(record, source, request, bill, OT03.equals(type), behavior, type, subrange, sequence);
        if (!OT03.equals(type)) {
            record.setRecordStatus(ACTIVE);
            applyExtensions(record.getId(), request, now);
        } else {
            int remaining = countDocuments(record.getId());
            record.setRecordStatus(remaining == 0 ? DELETED : ACTIVE);
        }
        record.setVersionNo(nextVersion(record));
        tradeInfoMapper.update(record);
        return record;
    }

    /**
     * 首次写入贸易信息前一次性校准 6 张贸易背景表对应的独立发号序列水位，避免存量库触发主键冲突。
     *
     * <p>实现要点：采用双重检查锁仅执行一次，读取 6 张表当前 `MAX(id)` 并通过
     * {@link SequenceSource#ensureAtLeast} 推进序列水位，不阻塞后续并发写入。
     */
    private void ensureSequencesCalibrated() {
        if (sequencesCalibrated) {
            return;
        }
        synchronized (sequenceCalibrationLock) {
            if (sequencesCalibrated) {
                return;
            }
            sequenceSource.ensureAtLeast(SEQ_TRADE_INFO_ID, tradeInfoMapper.findMaxId());
            sequenceSource.ensureAtLeast(SEQ_CONTRACT_ID, tradeInfoMapper.findMaxContractId());
            sequenceSource.ensureAtLeast(SEQ_INVOICE_ID, tradeInfoMapper.findMaxInvoiceId());
            sequenceSource.ensureAtLeast(SEQ_VOUCHER_ID, tradeInfoMapper.findMaxOtherVoucherId());
            sequenceSource.ensureAtLeast(SEQ_ATTACHMENT_ID, tradeInfoMapper.findMaxAttachmentId());
            sequenceSource.ensureAtLeast(SEQ_EXTENSION_ID, tradeInfoMapper.findMaxExtensionId());
            sequencesCalibrated = true;
        }
    }

    private void fillSummary(
        TradeInfoRecord record,
        MessageRecord source,
        ParsedXmlMessage request,
        BillRecord bill,
        boolean deleteOperation,
        String behavior,
        String type,
        String subrange,
        String sequence
    ) {
        record.setBillId(bill.getId());
        record.setPackageNo(bill.getPackageNo());
        record.setSubrange(subrange);
        Long[] range = parseRange(subrange);
        record.setRangeStartNo(range == null ? null : range[0]);
        record.setRangeEndNo(range == null ? null : range[1]);
        record.setBillBehavior(behavior);
        record.setBillBehaviorSeq(sequence);
        record.setRegistrationDate(request.getTradeRegistrationDate());
        record.setRegistrationType(type);
        if (!deleteOperation) {
            record.setTradeAmount(request.getTradeAmount());
            record.setTradeMode(trim(request.getTradeMode()));
            record.setIsVerified(trim(request.getTradeVerified()));
            record.setNotes(trim(request.getTradeNotes()));
            copyParty(request.getTradeBuyer(), true, record);
            copyParty(request.getTradeSeller(), false, record);
            copyParty(request.getTradeRegistrant(), null, record);
        }
        record.setLastMessageInstanceId(source.getId());
        record.setUpdatedAt(LocalDateTime.now(clock));
    }

    private void copyParty(
        ParticipantReference reference,
        Boolean buyerSide,
        TradeInfoRecord record
    ) {
        if (reference == null) {
            return;
        }
        String partyKind = reference.hasDirectSubjectIdentifier()
            ? PARTY_DIRECT
            : PARTY_INDIRECT;
        if (buyerSide == null) {
            record.setRegistrantChannelCode(reference.getChannelCode());
            record.setRegistrantIdentifier(reference.getIdentifier());
            record.setRegistrantName(reference.getName());
            record.setRegistrantSocCode(reference.getSocialCode());
            record.setRegistrantDistType(reference.getDistributionType());
            record.setRegistrantPartyKind(partyKind);
            record.setRegistrantTicketAccount(reference.getTicketAccountNo());
            record.setRegistrantBankAccountName(reference.getBankAccountName());
            record.setRegistrantBankAccountNo(reference.getBankAccountNo());
            record.setRegistrantOpenBranchId(reference.getBankOpenBranchId());
        } else if (buyerSide) {
            record.setBuyerChannelCode(reference.getChannelCode());
            record.setBuyerIdentifier(reference.getIdentifier());
            record.setBuyerName(reference.getName());
            record.setBuyerSocCode(reference.getSocialCode());
            record.setBuyerDistType(reference.getDistributionType());
            record.setBuyerPartyKind(partyKind);
            record.setBuyerTicketAccount(reference.getTicketAccountNo());
            record.setBuyerBankAccountName(reference.getBankAccountName());
            record.setBuyerBankAccountNo(reference.getBankAccountNo());
            record.setBuyerOpenBranchId(reference.getBankOpenBranchId());
        } else {
            record.setSellerChannelCode(reference.getChannelCode());
            record.setSellerIdentifier(reference.getIdentifier());
            record.setSellerName(reference.getName());
            record.setSellerSocCode(reference.getSocialCode());
            record.setSellerDistType(reference.getDistributionType());
            record.setSellerPartyKind(partyKind);
            record.setSellerTicketAccount(reference.getTicketAccountNo());
            record.setSellerBankAccountName(reference.getBankAccountName());
            record.setSellerBankAccountNo(reference.getBankAccountNo());
            record.setSellerOpenBranchId(reference.getBankOpenBranchId());
        }
    }

    private void validateDocumentsForCreate(ParsedXmlMessage request) {
        validateDocuments(request, false);
        int total = request.getTradeContracts().size()
            + request.getTradeInvoices().size()
            + request.getTradeOtherVouchers().size();
        if (total == 0) {
            throw validation(
                "TRADE_INFO_DOCUMENT_MISSING",
                "贸易信息至少关联合同、发票或其他凭证之一"
            );
        }
        if (total > tradeBackgroundPolicy.getDocumentLimit()) {
            throw documentLimit();
        }
    }

    private void validateDocumentsForModify(
        Long tradeInfoId,
        ParsedXmlMessage request
    ) {
        validateDocuments(request, false);
        if (documentCount(request) == 0) {
            throw validation(
                "TRADE_INFO_DOCUMENT_MISSING",
                "修改贸易信息时至少提供一条跟单信息"
            );
        }
        assertDocumentsExist(tradeInfoId, request);
    }

    private void validateDocumentsForDelete(
        Long tradeInfoId,
        ParsedXmlMessage request
    ) {
        validateDocuments(request, true);
        if (documentCount(request) == 0) {
            throw validation(
                "TRADE_INFO_DOCUMENT_MISSING",
                "删除贸易信息时至少提供一条跟单信息"
            );
        }
        assertDocumentsExist(tradeInfoId, request);
    }

    private void validateDocumentsForSupplement(
        Long tradeInfoId,
        ParsedXmlMessage request
    ) {
        validateDocuments(request, false);
        if (documentCount(request) == 0) {
            throw validation(
                "TRADE_INFO_DOCUMENT_MISSING",
                "补充贸易信息时至少提供一条跟单信息"
            );
        }
        assertDocumentsAbsent(tradeInfoId, request);
        int existing = tradeInfoMapper.findContracts(tradeInfoId).size()
            + tradeInfoMapper.findInvoices(tradeInfoId).size()
            + tradeInfoMapper.findOtherVouchers(tradeInfoId).size();
        if (existing + documentCount(request)
            > tradeBackgroundPolicy.getDocumentLimit()) {
            throw documentLimit();
        }
    }

    /**
     * 在任何写操作前确认修改/删除的明细全部存在，避免部分更新后才发现缺失。
     */
    private void assertDocumentsExist(
        Long tradeInfoId,
        ParsedXmlMessage request
    ) {
        for (TradeContractInfo contract : request.getTradeContracts()) {
            if (tradeInfoMapper.findContract(tradeInfoId, contract.getContNo())
                == null) {
                throw validation(
                    "TRADE_INFO_CONTRACT_NOT_FOUND",
                    "合同不存在：" + contract.getContNo()
                );
            }
        }
        for (TradeInvoiceInfo invoice : request.getTradeInvoices()) {
            if (tradeInfoMapper.findInvoice(
                tradeInfoId,
                invoice.getInvoiceCode(),
                invoice.getInvoiceNo()
            ) == null) {
                throw validation(
                    "TRADE_INFO_INVOICE_NOT_FOUND",
                    "发票不存在："
                        + invoice.getInvoiceCode() + "/" + invoice.getInvoiceNo()
                );
            }
        }
        for (TradeOtherVoucherInfo voucher : request.getTradeOtherVouchers()) {
            if (tradeInfoMapper.findOtherVoucher(
                tradeInfoId,
                voucher.getVoucherNo()
            ) == null) {
                throw validation(
                    "TRADE_INFO_VOUCHER_NOT_FOUND",
                    "其他凭证不存在：" + voucher.getVoucherNo()
                );
            }
        }
    }

    /**
     * 在补充前确认明细全部不存在，避免插入到一半才发现编号已占用。
     */
    private void assertDocumentsAbsent(
        Long tradeInfoId,
        ParsedXmlMessage request
    ) {
        for (TradeContractInfo contract : request.getTradeContracts()) {
            if (tradeInfoMapper.findContract(tradeInfoId, contract.getContNo())
                != null) {
                throw validation(
                    "TRADE_INFO_DOCUMENT_DUPLICATED",
                    "补充的合同已存在：" + contract.getContNo()
                );
            }
        }
        for (TradeInvoiceInfo invoice : request.getTradeInvoices()) {
            if (tradeInfoMapper.findInvoice(
                tradeInfoId,
                invoice.getInvoiceCode(),
                invoice.getInvoiceNo()
            ) != null) {
                throw validation(
                    "TRADE_INFO_DOCUMENT_DUPLICATED",
                    "补充的发票已存在："
                        + invoice.getInvoiceCode() + "/" + invoice.getInvoiceNo()
                );
            }
        }
        for (TradeOtherVoucherInfo voucher : request.getTradeOtherVouchers()) {
            if (tradeInfoMapper.findOtherVoucher(
                tradeInfoId,
                voucher.getVoucherNo()
            ) != null) {
                throw validation(
                    "TRADE_INFO_DOCUMENT_DUPLICATED",
                    "补充的其他凭证已存在：" + voucher.getVoucherNo()
                );
            }
        }
    }

    private BusinessValidationException documentLimit() {
        return validation(
            "TRADE_INFO_DOCUMENT_LIMIT_EXCEEDED",
            "同一票据行为的跟单信息不能超过 "
                + tradeBackgroundPolicy.getDocumentLimit()
                + " 条"
        );
    }

    /**
     * 校验明细字段、请求内唯一性和附件格式；删除操作只校验自然键。
     */
    private void validateDocuments(ParsedXmlMessage request, boolean delete) {
        Set<String> contractNos = new HashSet<String>();
        for (TradeContractInfo contract : request.getTradeContracts()) {
            String contNo = required(
                contract.getContNo(),
                "TRADE_INFO_CONTRACT_INVALID",
                "合同编号不能为空"
            );
            if (!contractNos.add(contNo)) {
                throw validation(
                    "TRADE_INFO_DOCUMENT_DUPLICATED",
                    "同一请求中合同编号不能重复：" + contNo
                );
            }
            if (delete) {
                continue;
            }
            String contType = required(
                contract.getContType(),
                "TRADE_INFO_CONTRACT_INVALID",
                "合同分类不能为空"
            );
            if (!"TIT01".equals(contType) && !"TIT02".equals(contType)) {
                throw validation(
                    "TRADE_INFO_CONTRACT_INVALID",
                    "合同分类必须为 TIT01 合同或 TIT02 订单"
                );
            }
            validateTradeMode(contract.getContTradeMode());
            if (contract.getContDate() == null) {
                throw validation(
                    "TRADE_INFO_CONTRACT_INVALID",
                    "合同发生日期不能为空"
                );
            }
            if (contract.getContAmount() == null
                || contract.getContAmount().signum() <= 0) {
                throw validation(
                    "TRADE_INFO_CONTRACT_INVALID",
                    "合同金额必须大于零"
                );
            }
            validateAttachments(
                contract.getAttachmentNos(),
                "TRADE_INFO_CONTRACT_INVALID"
            );
        }

        Set<String> invoiceKeys = new HashSet<String>();
        for (TradeInvoiceInfo invoice : request.getTradeInvoices()) {
            String invoiceNo = required(
                invoice.getInvoiceNo(),
                "TRADE_INFO_INVOICE_INVALID",
                "发票号码不能为空"
            );
            String invoiceCode = required(
                invoice.getInvoiceCode(),
                "TRADE_INFO_INVOICE_INVALID",
                "发票代码不能为空"
            );
            if (!invoiceNo.matches("[0-9]{1,20}")) {
                throw validation(
                    "TRADE_INFO_INVOICE_INVALID",
                    "发票号码必须为 1–20 位数字"
                );
            }
            if (!invoiceCode.matches("[0-9]{1,12}")) {
                throw validation(
                    "TRADE_INFO_INVOICE_INVALID",
                    "发票代码必须为 1–12 位数字"
                );
            }
            if (!invoiceKeys.add(invoiceCode + "|" + invoiceNo)) {
                throw validation(
                    "TRADE_INFO_DOCUMENT_DUPLICATED",
                    "同一请求中发票代码和号码不能重复：" + invoiceCode + "/" + invoiceNo
                );
            }
            if (delete) {
                continue;
            }
            if (invoice.getInvoiceAmount() == null) {
                throw validation(
                    "TRADE_INFO_INVOICE_INVALID",
                    "发票金额不能为空"
                );
            }
            if (invoice.getInvoiceDate() == null) {
                throw validation(
                    "TRADE_INFO_INVOICE_INVALID",
                    "开票日期不能为空"
                );
            }
            if (invoice.getInvoiceType() != null
                && !"IT01".equals(invoice.getInvoiceType())
                && !"IT02".equals(invoice.getInvoiceType())
                && !"IT03".equals(invoice.getInvoiceType())) {
                throw validation(
                    "TRADE_INFO_INVOICE_INVALID",
                    "发票种类必须为 IT01–IT03"
                );
            }
            validateAttachments(
                invoice.getAttachmentNos(),
                "TRADE_INFO_INVOICE_INVALID"
            );
        }

        Set<String> voucherNos = new HashSet<String>();
        for (TradeOtherVoucherInfo voucher : request.getTradeOtherVouchers()) {
            String voucherNo = required(
                voucher.getVoucherNo(),
                "TRADE_INFO_VOUCHER_INVALID",
                "其他凭证编号不能为空"
            );
            if (!voucherNo.matches("[A-Za-z0-9]{1,32}")) {
                throw validation(
                    "TRADE_INFO_VOUCHER_INVALID",
                    "其他凭证编号必须为 1–32 位字母或数字"
                );
            }
            if (!voucherNos.add(voucherNo)) {
                throw validation(
                    "TRADE_INFO_DOCUMENT_DUPLICATED",
                    "同一请求中其他凭证编号不能重复：" + voucherNo
                );
            }
            if (delete) {
                continue;
            }
            if (trim(voucher.getPurpose()) == null) {
                throw validation(
                    "TRADE_INFO_VOUCHER_INVALID",
                    "其他凭证用途不能为空"
                );
            }
            if (voucher.getAttachmentNos().isEmpty()) {
                throw validation(
                    "TRADE_INFO_ATTACHMENT_REQUIRED",
                    "其他凭证必须至少包含一个附件编号：" + voucherNo
                );
            }
            validateAttachments(
                voucher.getAttachmentNos(),
                "TRADE_INFO_VOUCHER_INVALID"
            );
        }
    }

    private void validateAttachments(List<String> attachmentNos, String code) {
        for (String attachmentNo : attachmentNos) {
            if (attachmentNo == null
                || !attachmentNo.matches("[A-Za-z0-9]{1,32}")) {
                throw validation(
                    code,
                    "附件编号必须为 1–32 位字母或数字"
                );
            }
        }
    }

    /**
     * 写入明细；最松模式下重复编号跳过，标准模式及以上已在校验阶段拦截。
     */
    private void insertDocuments(
        Long tradeInfoId,
        ParsedXmlMessage request,
        LocalDateTime now
    ) {
        for (TradeContractInfo contract : request.getTradeContracts()) {
            if (tradeInfoMapper.findContract(tradeInfoId, contract.getContNo())
                == null) {
                insertContract(tradeInfoId, contract, now);
            }
        }
        for (TradeInvoiceInfo invoice : request.getTradeInvoices()) {
            if (tradeInfoMapper.findInvoice(
                tradeInfoId,
                invoice.getInvoiceCode(),
                invoice.getInvoiceNo()
            ) == null) {
                insertInvoice(tradeInfoId, invoice, now);
            }
        }
        for (TradeOtherVoucherInfo voucher : request.getTradeOtherVouchers()) {
            if (tradeInfoMapper.findOtherVoucher(
                tradeInfoId,
                voucher.getVoucherNo()
            ) == null) {
                insertOtherVoucher(tradeInfoId, voucher, now);
            }
        }
    }

    private void insertContract(
        Long tradeInfoId,
        TradeContractInfo contract,
        LocalDateTime now
    ) {
        TradeContractRecord record = new TradeContractRecord();
        record.setId(sequenceSource.next(SEQ_CONTRACT_ID));
        record.setTradeInfoId(tradeInfoId);
        record.setContType(contract.getContType());
        record.setContTradeMode(trim(contract.getContTradeMode()));
        record.setContNo(contract.getContNo());
        record.setContDate(contract.getContDate());
        record.setContAmount(contract.getContAmount());
        record.setCreatedAt(now);
        record.setUpdatedAt(now);
        tradeInfoMapper.insertContract(record);
        insertAttachments(
            tradeInfoId,
            DOC_CONTRACT,
            contract.getContNo(),
            contract.getAttachmentNos(),
            now
        );
    }

    private void insertInvoice(
        Long tradeInfoId,
        TradeInvoiceInfo invoice,
        LocalDateTime now
    ) {
        TradeInvoiceRecord record = new TradeInvoiceRecord();
        record.setId(sequenceSource.next(SEQ_INVOICE_ID));
        record.setTradeInfoId(tradeInfoId);
        record.setCheckCode(trim(invoice.getCheckCode()));
        record.setInvoiceNo(invoice.getInvoiceNo());
        record.setInvoiceCode(invoice.getInvoiceCode());
        record.setInvoiceAmount(invoice.getInvoiceAmount());
        record.setAmountWithTax(invoice.getAmountWithTax());
        record.setAmountWithoutTax(invoice.getAmountWithoutTax());
        record.setInvoiceDate(invoice.getInvoiceDate());
        record.setInvoiceType(trim(invoice.getInvoiceType()));
        record.setCreatedAt(now);
        record.setUpdatedAt(now);
        tradeInfoMapper.insertInvoice(record);
        insertAttachments(
            tradeInfoId,
            DOC_INVOICE,
            invoice.getInvoiceCode() + invoice.getInvoiceNo(),
            invoice.getAttachmentNos(),
            now
        );
    }

    private void insertOtherVoucher(
        Long tradeInfoId,
        TradeOtherVoucherInfo voucher,
        LocalDateTime now
    ) {
        TradeOtherVoucherRecord record = new TradeOtherVoucherRecord();
        record.setId(sequenceSource.next(SEQ_VOUCHER_ID));
        record.setTradeInfoId(tradeInfoId);
        record.setVoucherNo(voucher.getVoucherNo());
        record.setPurpose(trim(voucher.getPurpose()));
        record.setCreatedAt(now);
        record.setUpdatedAt(now);
        tradeInfoMapper.insertOtherVoucher(record);
        insertAttachments(
            tradeInfoId,
            DOC_OTHER,
            voucher.getVoucherNo(),
            voucher.getAttachmentNos(),
            now
        );
    }

    /**
     * 修改明细；最松模式下目标不存在时按新增处理，标准模式及以上已在校验阶段拦截。
     */
    private void updateDocuments(
        Long tradeInfoId,
        ParsedXmlMessage request,
        LocalDateTime now
    ) {
        for (TradeContractInfo contract : request.getTradeContracts()) {
            TradeContractRecord existing = tradeInfoMapper.findContract(
                tradeInfoId,
                contract.getContNo()
            );
            if (existing == null) {
                insertContract(tradeInfoId, contract, now);
                continue;
            }
            existing.setContType(contract.getContType());
            existing.setContTradeMode(trim(contract.getContTradeMode()));
            existing.setContDate(contract.getContDate());
            existing.setContAmount(contract.getContAmount());
            existing.setUpdatedAt(now);
            tradeInfoMapper.updateContract(existing);
            replaceAttachments(
                tradeInfoId,
                DOC_CONTRACT,
                contract.getContNo(),
                contract.getAttachmentNos(),
                now
            );
        }
        for (TradeInvoiceInfo invoice : request.getTradeInvoices()) {
            TradeInvoiceRecord existing = tradeInfoMapper.findInvoice(
                tradeInfoId,
                invoice.getInvoiceCode(),
                invoice.getInvoiceNo()
            );
            if (existing == null) {
                insertInvoice(tradeInfoId, invoice, now);
                continue;
            }
            existing.setCheckCode(trim(invoice.getCheckCode()));
            existing.setInvoiceAmount(invoice.getInvoiceAmount());
            existing.setAmountWithTax(invoice.getAmountWithTax());
            existing.setAmountWithoutTax(invoice.getAmountWithoutTax());
            existing.setInvoiceDate(invoice.getInvoiceDate());
            existing.setInvoiceType(trim(invoice.getInvoiceType()));
            existing.setUpdatedAt(now);
            tradeInfoMapper.updateInvoice(existing);
            replaceAttachments(
                tradeInfoId,
                DOC_INVOICE,
                invoice.getInvoiceCode() + invoice.getInvoiceNo(),
                invoice.getAttachmentNos(),
                now
            );
        }
        for (TradeOtherVoucherInfo voucher : request.getTradeOtherVouchers()) {
            TradeOtherVoucherRecord existing = tradeInfoMapper.findOtherVoucher(
                tradeInfoId,
                voucher.getVoucherNo()
            );
            if (existing == null) {
                insertOtherVoucher(tradeInfoId, voucher, now);
                continue;
            }
            existing.setPurpose(trim(voucher.getPurpose()));
            existing.setUpdatedAt(now);
            tradeInfoMapper.updateOtherVoucher(existing);
            replaceAttachments(
                tradeInfoId,
                DOC_OTHER,
                voucher.getVoucherNo(),
                voucher.getAttachmentNos(),
                now
            );
        }
    }

    /**
     * 删除明细；最松模式下目标不存在时跳过，标准模式及以上已在校验阶段拦截。
     */
    private void deleteDocuments(Long tradeInfoId, ParsedXmlMessage request) {
        for (TradeContractInfo contract : request.getTradeContracts()) {
            if (tradeInfoMapper.findContract(tradeInfoId, contract.getContNo())
                == null) {
                continue;
            }
            tradeInfoMapper.deleteContract(tradeInfoId, contract.getContNo());
            tradeInfoMapper.deleteAttachmentsByDocument(
                tradeInfoId,
                DOC_CONTRACT,
                contract.getContNo()
            );
        }
        for (TradeInvoiceInfo invoice : request.getTradeInvoices()) {
            if (tradeInfoMapper.findInvoice(
                tradeInfoId,
                invoice.getInvoiceCode(),
                invoice.getInvoiceNo()
            ) == null) {
                continue;
            }
            tradeInfoMapper.deleteInvoice(
                tradeInfoId,
                invoice.getInvoiceCode(),
                invoice.getInvoiceNo()
            );
            tradeInfoMapper.deleteAttachmentsByDocument(
                tradeInfoId,
                DOC_INVOICE,
                invoice.getInvoiceCode() + invoice.getInvoiceNo()
            );
        }
        for (TradeOtherVoucherInfo voucher : request.getTradeOtherVouchers()) {
            if (tradeInfoMapper.findOtherVoucher(
                tradeInfoId,
                voucher.getVoucherNo()
            ) == null) {
                continue;
            }
            tradeInfoMapper.deleteOtherVoucher(
                tradeInfoId,
                voucher.getVoucherNo()
            );
            tradeInfoMapper.deleteAttachmentsByDocument(
                tradeInfoId,
                DOC_OTHER,
                voucher.getVoucherNo()
            );
        }
    }

    private void replaceAttachments(
        Long tradeInfoId,
        String documentType,
        String documentNo,
        List<String> attachmentNos,
        LocalDateTime now
    ) {
        tradeInfoMapper.deleteAttachmentsByDocument(
            tradeInfoId,
            documentType,
            documentNo
        );
        insertAttachments(
            tradeInfoId,
            documentType,
            documentNo,
            attachmentNos,
            now
        );
    }

    private void insertAttachments(
        Long tradeInfoId,
        String documentType,
        String documentNo,
        List<String> attachmentNos,
        LocalDateTime now
    ) {
        for (String attachmentNo : attachmentNos) {
            TradeAttachmentRecord attachment = new TradeAttachmentRecord();
            attachment.setId(sequenceSource.next(SEQ_ATTACHMENT_ID));
            attachment.setTradeInfoId(tradeInfoId);
            attachment.setDocumentType(documentType);
            attachment.setDocumentNo(documentNo);
            attachment.setAttachmentNo(attachmentNo);
            attachment.setCreatedAt(now);
            tradeInfoMapper.insertAttachment(attachment);
        }
    }

    /**
     * 保存扩展属性；报文未带扩展属性时保留原值，避免修改报文误清空。
     */
    private void applyExtensions(
        Long tradeInfoId,
        ParsedXmlMessage request,
        LocalDateTime now
    ) {
        Map<String, String> extensions = request.getExtensions();
        if (extensions == null || extensions.isEmpty()) {
            return;
        }
        tradeInfoMapper.deleteExtensionsByTradeInfo(tradeInfoId);
        int sortNo = 1;
        for (Map.Entry<String, String> entry : extensions.entrySet()) {
            TradeInfoExtensionRecord record = new TradeInfoExtensionRecord();
            record.setId(sequenceSource.next(SEQ_EXTENSION_ID));
            record.setTradeInfoId(tradeInfoId);
            record.setExtName(entry.getKey());
            record.setExtValue(entry.getValue());
            record.setSortNo(sortNo++);
            record.setCreatedAt(now);
            tradeInfoMapper.insertExtension(record);
        }
    }

    private void clearDocuments(Long tradeInfoId) {
        for (TradeContractRecord contract : tradeInfoMapper.findContracts(
            tradeInfoId
        )) {
            tradeInfoMapper.deleteContract(tradeInfoId, contract.getContNo());
        }
        for (TradeInvoiceRecord invoice : tradeInfoMapper.findInvoices(
            tradeInfoId
        )) {
            tradeInfoMapper.deleteInvoice(
                tradeInfoId,
                invoice.getInvoiceCode(),
                invoice.getInvoiceNo()
            );
        }
        for (TradeOtherVoucherRecord voucher :
            tradeInfoMapper.findOtherVouchers(tradeInfoId)) {
            tradeInfoMapper.deleteOtherVoucher(tradeInfoId, voucher.getVoucherNo());
        }
        tradeInfoMapper.deleteAttachmentsByTradeInfo(tradeInfoId);
        tradeInfoMapper.deleteExtensionsByTradeInfo(tradeInfoId);
    }

    private int countDocuments(Long tradeInfoId) {
        return tradeInfoMapper.findContracts(tradeInfoId).size()
            + tradeInfoMapper.findInvoices(tradeInfoId).size()
            + tradeInfoMapper.findOtherVouchers(tradeInfoId).size();
    }

    private int documentCount(ParsedXmlMessage request) {
        return request.getTradeContracts().size()
            + request.getTradeInvoices().size()
            + request.getTradeOtherVouchers().size();
    }

    private void validateTradeMode(String tradeMode) {
        String value = trim(tradeMode);
        if (value == null) {
            return;
        }
        if (!"TM01".equals(value)
            && !"TM02".equals(value)
            && !"TM03".equals(value)
            && !"TM04".equals(value)) {
            throw validation(
                "TRADE_INFO_TRADE_MODE_INVALID",
                "贸易方式必须为 TM01–TM04"
            );
        }
    }

    private boolean collectionCompleted(BillRecord bill) {
        if (!"CS03".equals(bill.getBillSource())) {
            return false;
        }
        String status = bill.getBillStatus();
        return "已收票".equals(status)
            || "已到期".equals(status)
            || "已结清".equals(status)
            || "已终止".equals(status);
    }

    private boolean sameLegalEntity(
        ParticipantReference reference,
        String channelCode,
        String identifier
    ) {
        if (reference == null) {
            return false;
        }
        String referenceIdentifier = reference.getSocialCode() == null
            ? reference.getIdentifier()
            : reference.getSocialCode();
        return eligibilityService.sameLegalEntity(
            reference.getChannelCode(),
            referenceIdentifier,
            channelCode,
            identifier
        );
    }

    private static Long[] parseRange(String subrange) {
        if (subrange == null || subrange.isEmpty() || "0".equals(subrange)) {
            return null;
        }
        String[] parts = subrange.split(",");
        if (parts.length != 2) {
            return null;
        }
        try {
            return new Long[] {
                Long.valueOf(parts[0].trim()),
                Long.valueOf(parts[1].trim())
            };
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static Long nextVersion(TradeInfoRecord record) {
        Long version = record.getVersionNo();
        return version == null ? 1L : version + 1L;
    }

    private static String required(String value, String code, String message) {
        if (value == null || value.trim().isEmpty()) {
            throw new BusinessValidationException(code, message);
        }
        return value.trim();
    }

    private static BusinessValidationException validation(
        String code,
        String message
    ) {
        return new BusinessValidationException(code, message);
    }

    private static String trim(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * 生成 CIM.001 成功确认。
     */
    private void generateConfirmation(
        MessageRecord source,
        ParsedXmlMessage request,
        String receiver,
        String note
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        MessageRecord confirmation = messageRecorder.recordGenerated(
            "CIM.001.002",
            xmlWriter.cim001(
                messageId,
                LocalDateTime.now(clock),
                request.getMessageId(),
                request.getMessageCreatedAt(),
                properties.getSuccessCode(),
                note,
                null
            ),
            headerFactory.outgoing(
                "CIM.001.002",
                messageId,
                properties.getExchangeChannelCode(),
                receiver,
                receiver,
                receiver,
                "D"
            ),
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            source.getBusinessCaseId(),
            "EXCHANGE",
            orchestrationLogicalDirection(receiver),
            "GENERATED"
        );
        outboxService.enqueueToA(confirmation, 1);
    }

    /**
     * 生成 CIM.001 失败确认。
     */
    private void generateFailure(
        MessageRecord source,
        ParsedXmlMessage request,
        String receiver,
        BusinessValidationException exception
    ) {
        String messageId = messageIdService.nextExchangeMessageId();
        MessageRecord confirmation = messageRecorder.recordGenerated(
            "CIM.001.002",
            xmlWriter.cim001(
                messageId,
                LocalDateTime.now(clock),
                request.getMessageId(),
                request.getMessageCreatedAt(),
                properties.getFailureCode(),
                exception.getCode() + ": " + exception.getMessage(),
                null
            ),
            headerFactory.outgoing(
                "CIM.001.002",
                messageId,
                properties.getExchangeChannelCode(),
                receiver,
                receiver,
                receiver,
                "D"
            ),
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            source.getBusinessCaseId(),
            "EXCHANGE",
            orchestrationLogicalDirection(receiver),
            "GENERATED"
        );
        outboxService.enqueueToA(confirmation, 1);
        messageMapper.markProcessed(
            source.getId(),
            "REJECTED",
            exception.getCode(),
            properties.getFailureCode(),
            source.getBusinessCaseId()
        );
    }

    private String orchestrationChannel(MessageRecord source) {
        return source.getSenderChannelCode() == null
            ? properties.getParticipantA().getChannelCode()
            : source.getSenderChannelCode();
    }

    private String orchestrationLogicalDirection(String channel) {
        if (properties.getParticipantA().getChannelCode().equals(channel)) {
            return "EX_TO_A";
        }
        return properties.isExternalCallbackChannel(channel) ? "EX_TO_EXT" : "EX_TO_B";
    }
}
