package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BranchTraderRecord;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.TradeBillDetail;
import com.finance.billsim.domain.TradeBillRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import com.finance.billsim.protocol.SimulatorXmlWriter;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 交易族共用报文确认、失败、票据明细和区间工具。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `properties`、`subjectMapper`、`messageRecorder`、`messageMapper`、`messageIdService`、`headerFactory`、`xmlWriter`、`outboxService`、`tradeFamilyMapper`；主要入口包括 `TradeSupportService`、`requireCounterparty`、`defaultCounterpartyCode`、`counterpartyFor`、`saveBills`、`saveBills`、`billsFor`、`confirm`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class TradeSupportService {
    private final SimulatorProperties properties;
    private final BusinessSubjectMapper subjectMapper;
    private final MessageRecorder messageRecorder;
    private final MessageMapper messageMapper;
    private final MessageIdService messageIdService;
    private final TransportHeaderFactory headerFactory;
    private final SimulatorXmlWriter xmlWriter;
    private final OutboxService outboxService;
    private final TradeFamilyMapper tradeFamilyMapper;
    private final Clock clock;

    /**
     * 构造 `TradeSupportService` 并保存运行期协作者。注入内容包括：properties对象，类型为 `SimulatorProperties`，作为“TradeSupportService”处理的输入、留痕组件，用于保存报文、状态或协议失败现场、报文持久化接口，用于读取或写入相关表、报文id业务组件，用于完成对应的校验、编排或持久化、传输报文头工厂，用于生成方向、参与机构和关联报文信息、XML 报文体生成组件，按 XSD 顺序构造字段、待发送箱业务组件，用于完成对应的校验、编排或持久化、交易family持久化接口，用于读取或写入相关表、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“TradeSupportService”处理的输入。
     * @param subjectMapper 主体持久化接口，用于解析动态报备的交易对手。
     * @param messageRecorder 留痕组件，用于保存报文、状态或协议失败现场。
     * @param messageMapper 报文持久化接口，用于读取或写入相关表。
     * @param messageIdService 报文id业务组件，用于完成对应的校验、编排或持久化。
     * @param headerFactory 传输报文头工厂，用于生成方向、参与机构和关联报文信息。
     * @param xmlWriter XML 报文体生成组件，按 XSD 顺序构造字段。
     * @param outboxService 待发送箱业务组件，用于完成对应的校验、编排或持久化。
     * @param tradeFamilyMapper 交易family持久化接口，用于读取或写入相关表。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public TradeSupportService(
        SimulatorProperties properties,
        BusinessSubjectMapper subjectMapper,
        MessageRecorder messageRecorder,
        MessageMapper messageMapper,
        MessageIdService messageIdService,
        TransportHeaderFactory headerFactory,
        SimulatorXmlWriter xmlWriter,
        OutboxService outboxService,
        TradeFamilyMapper tradeFamilyMapper,
        Clock clock
    ) {
        this.properties = properties;
        this.subjectMapper = subjectMapper;
        this.messageRecorder = messageRecorder;
        this.messageMapper = messageMapper;
        this.messageIdService = messageIdService;
        this.headerFactory = headerFactory;
        this.xmlWriter = xmlWriter;
        this.outboxService = outboxService;
        this.tradeFamilyMapper = tradeFamilyMapper;
        this.clock = clock;
    }

    /**
     * 将业务办理渠道代码解析为 9 位机构参与者代码（优先静态配置，其次动态报备机构主数据）。
     *
     * @param channelCode 6 位业务办理渠道代码。
     * @return 9 位机构参与者代码；无法解析时返回原渠道代码。
     */
    public String participantCodeForChannel(String channelCode) {
        if (channelCode == null || channelCode.trim().isEmpty()) {
            return channelCode;
        }
        if (properties.getParticipantA().getChannelCode().equals(channelCode)) {
            return properties.getParticipantA().getParticipantCode();
        }
        if (properties.getParticipantB().getChannelCode().equals(channelCode)) {
            return properties.getParticipantB().getParticipantCode();
        }
        if (properties.getExchangeChannelCode().equals(channelCode)) {
            return properties.getExchangeParticipantCode();
        }
        SimulatorProperties.Participant configured = properties.findByChannelCode(channelCode);
        if (configured != null && configured.getParticipantCode() != null) {
            return configured.getParticipantCode();
        }
        for (BranchParticipantRecord branch : subjectMapper.findBranches()) {
            if (channelCode.equals(branch.getBusinessChannelCode())
                && branch.getParticipantCode() != null
                && !branch.getParticipantCode().trim().isEmpty()) {
                return branch.getParticipantCode();
            }
        }
        return channelCode;
    }

    public SimulatorProperties.Participant requireCounterparty(String participantCode) {
        SimulatorProperties.Participant participant = resolveParticipant(participantCode);
        if (participant == null) {
            throw new BusinessValidationException(
                "TRADE_COUNTERPARTY_UNKNOWN",
                "未配置交易对手机构：" + participantCode
            );
        }
        return participant;
    }

    /**
     * 解析静态配置或通过上行报文动态报备的交易对手。
     *
     * <p>实现要点：优先使用静态配置；未命中时按参与者代码或渠道代码查询机构主数据，并投影为统一下行路由配置。
     *
     * @param participantCode 交易对手参与者代码或渠道代码。
     *
     * @return 返回已解析交易对手；不存在时返回 null。
     */
    private SimulatorProperties.Participant resolveParticipant(String participantCode) {
        SimulatorProperties.Participant configured =
            properties.findByParticipantCode(participantCode);
        if (configured != null) {
            return configured;
        }
        if (participantCode == null || participantCode.trim().isEmpty()) {
            return null;
        }
        BranchParticipantRecord branch =
            subjectMapper.findBranchByParticipantCode(participantCode);
        if (branch != null) {
            SimulatorProperties.Participant participant =
                new SimulatorProperties.Participant();
            participant.setChannelCode(branch.getBusinessChannelCode());
            participant.setParticipantCode(branch.getParticipantCode());
            participant.setSystemBankCode(branch.getSystemBankCode());
            participant.setName(branch.getFullNameZh());
            return participant;
        }
        BusinessChannelRecord channel = subjectMapper.findChannel(participantCode);
        if (channel != null) {
            SimulatorProperties.Participant participant =
                new SimulatorProperties.Participant();
            participant.setChannelCode(channel.getChannelCode());
            participant.setParticipantCode(channel.getChannelCode());
            participant.setName(channel.getChannelName());
            return participant;
        }
        return null;
    }

    /**
     * 确定`CounterpartyCode`的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：对输入做纯转换、比较或空值保护，不访问数据库，也不改变业务状态。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String defaultCounterpartyCode() {
        return properties.getParticipantB().getParticipantCode();
    }

    /**
     * 读取`erpartyFor`，供当前业务判断或响应组装使用。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param explicitCode 调用方显式指定的对手机构代码。
     *
     * @return 返回规范化后的字符串结果。
     */
    public String counterpartyFor(MessageRecord source, String explicitCode) {
        if (explicitCode != null
            && resolveParticipant(explicitCode) != null) {
            return explicitCode;
        }
        if (source.getCounterpartyCode() != null
            && resolveParticipant(source.getCounterpartyCode()) != null) {
            return source.getCounterpartyCode();
        }
        if (source.getReceiverParticipantCode() != null
            && !properties.getExchangeParticipantCode()
                .equals(source.getReceiverParticipantCode())
            && resolveParticipant(source.getReceiverParticipantCode()) != null) {
            return source.getReceiverParticipantCode();
        }
        return defaultCounterpartyCode();
    }

    /**
     * 解析报文实际发送渠道，供交易应答按原发送方路由。
     *
     * <p>实现要点：静态机构、动态报备机构参与者和业务渠道均可解析；非空但未命中主数据时
     * 保留原始发送方代码作为动态渠道，只有发送方缺失时才使用默认虚拟机构 B。
     *
     * @param source 已持久化的原始报文实例。
     *
     * @return 返回实际发送渠道代码或动态渠道代码。
     */
    public String senderChannelFor(MessageRecord source) {
        if (source == null
            || source.getSenderParticipantCode() == null
            || source.getSenderParticipantCode().trim().isEmpty()) {
            return properties.getParticipantB().getChannelCode();
        }
        return channelForParticipant(source.getSenderParticipantCode());
    }

    /**
     * 将静态或动态报备参与者代码解析为实际办理渠道。
     *
     * <p>实现要点：静态配置优先；未命中时查询已报备机构参与者和业务渠道。仍无法映射时
     * 保留原代码，使调用方按外部动态目标继续路由，不能静默回退虚拟机构 B。
     *
     * @param participantCode 参与者代码或渠道代码。
     *
     * @return 实际办理渠道；空值返回 null。
     */
    public String channelForParticipant(String participantCode) {
        if (participantCode == null || participantCode.trim().isEmpty()) {
            return null;
        }
        SimulatorProperties.Participant participant =
            resolveParticipant(participantCode);
        return participant == null
            ? participantCode
            : participant.getChannelCode();
    }

    /**
     * 解析本条上行报文的实际票据系统渠道。
     *
     * <p>实现要点：优先使用报文头发送参与者解析办理渠道，静态机构、动态报备机构和
     * 业务渠道均可解析；发送方缺失或无法解析时才使用调用方提供的业务回退渠道，
     * 不能把固定配置的机构 A 当成唯一申请人。
     *
     * @param source 已持久化的上行报文实例。
     * @param fallbackChannel 发送方不可解析时使用的业务渠道。
     *
     * @return 实际票据系统渠道。
     */
    public String ticketSystemChannel(MessageRecord source, String fallbackChannel) {
        if (source != null) {
            String channel = channelForParticipant(source.getSenderParticipantCode());
            if (channel != null && !channel.trim().isEmpty()) {
                return channel;
            }
        }
        return fallbackChannel;
    }

    /**
     * 解析本条上行报文的实际票据系统参与者代码。
     *
     * <p>实现要点：优先返回报文头已解析的发送参与者代码；缺失时按回退渠道查询
     * 静态机构配置，仍无法解析时保留渠道代码本身。
     *
     * @param source 已持久化的上行报文实例。
     * @param fallbackChannel 发送方不可解析时使用的业务渠道。
     *
     * @return 实际票据系统参与者代码或渠道代码。
     */
    public String ticketSystemParticipantCode(MessageRecord source, String fallbackChannel) {
        if (source != null
            && source.getSenderParticipantCode() != null
            && !source.getSenderParticipantCode().trim().isEmpty()) {
            return source.getSenderParticipantCode();
        }
        SimulatorProperties.Participant participant =
            properties.findByChannelCode(fallbackChannel);
        return participant == null ? fallbackChannel : participant.getParticipantCode();
    }

    /**
     * 按实际接收渠道确定下行逻辑方向。
     *
     * <p>实现要点：机构 A 只表示配置中的默认票据系统渠道，接收方为 A 时返回
     * `EX_TO_A`，外部报备渠道返回 `EX_TO_EXT`，其余内部虚拟渠道返回 `EX_TO_B`。
     *
     * @param receiverChannel 下行报文实际接收渠道。
     *
     * @return 逻辑方向代码。
     */
    public String logicalDirectionTo(String receiverChannel) {
        if (properties.getParticipantA().getChannelCode().equals(receiverChannel)) {
            return "EX_TO_A";
        }
        return properties.isExternalCallbackChannel(receiverChannel)
            ? "EX_TO_EXT"
            : "EX_TO_B";
    }

    /**
     * 保存`saveBills`记录，并在写入前补齐业务案例、报文实例和状态关联。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联。
     *
     * @param objectType 关联业务对象类型。
     * @param objectId 关联业务对象主键。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param bills 待处理的b集合。
     * @param status 需要写入或查询的业务状态。
     */
    public void saveBills(
        String objectType,
        Long objectId,
        ParsedXmlMessage request,
        List<BillRecord> bills,
        String status
    ) {
        List<TradeBillDetail> details =
            request.getTradeBills() != null && !request.getTradeBills().isEmpty()
                ? request.getTradeBills()
                : request.getAddBills();
        List<TradeBillDetail> remaining = details == null
            ? new ArrayList<TradeBillDetail>()
            : new ArrayList<TradeBillDetail>(details);
        for (BillRecord bill : bills) {
            TradeBillDetail detail = matchAndRemoveDetail(remaining, bill);
            tradeFamilyMapper.insertTradeBill(
                instrument(objectType, objectId, bill, detail, status)
            );
        }
    }

    /**
     * 按票据包号与子票区间匹配对应的报文票据明细，避免多票据或顺序不一致时发生字段错位。
     */
    private TradeBillDetail matchAndRemoveDetail(
        List<TradeBillDetail> remaining,
        BillRecord bill
    ) {
        String billRange = defaultRange(bill);
        for (int index = 0; index < remaining.size(); index++) {
            TradeBillDetail candidate = remaining.get(index);
            if (bill.getPackageNo().equals(candidate.getPackageNo())
                && billRange.equals(candidate.getSubrange())) {
                remaining.remove(index);
                return candidate;
            }
        }
        for (int index = 0; index < remaining.size(); index++) {
            TradeBillDetail candidate = remaining.get(index);
            if (bill.getPackageNo().equals(candidate.getPackageNo())) {
                remaining.remove(index);
                return candidate;
            }
        }
        return new TradeBillDetail();
    }

    /**
     * 按票据包号和可选子票区间精确加行锁读取子票记录，防止拆包票错锁其他子票。
     *
     * @param businessMapper 票据主档持久化接口。
     * @param packageNo 30 位票据包号。
     * @param subrange 12 位起止序号组成的子票区间（可为空）。
     * @return 加锁后的票据记录；不存在时返回 null。
     */
    public BillRecord lockBill(
        BusinessMapper businessMapper,
        String packageNo,
        String subrange
    ) {
        if (packageNo == null || packageNo.trim().isEmpty()) {
            return null;
        }
        if (subrange != null && subrange.contains(",")) {
            String[] parts = subrange.split(",");
            if (parts.length == 2) {
                try {
                    long start = Long.parseLong(parts[0].trim());
                    long end = Long.parseLong(parts[1].trim());
                    BillRecord exact = businessMapper.findBillForUpdateByPackageAndRange(
                        packageNo,
                        start,
                        end
                    );
                    if (exact != null) {
                        return exact;
                    }
                } catch (NumberFormatException ignored) {
                    // 非法区间回退到按包号查询并由后续区间一致性校验拦截。
                }
            }
        }
        return businessMapper.findBillForUpdate(packageNo);
    }

    /**
     * 按 CPES 票据交易分册口径统一校验单张标的票据的可交易资格。
     *
     * @param bill 票据主档记录。
     * @param expectedCdType 报文申报的票据种类（AC01/AC02，可为空）。
     * @param minMaturityAfter 到期日必须晚于的日期基准（通常为结算日或到期结算日，可为空）。
     * @param allowProcessing 是否允许票据已处于“处理中”（仅用于同一报价/申请修改重发）。
     * @param expectedSubrange 报文申报的子票区间（可为空）。
     * @param expectedAmount 报文申报的票面金额（可为空）。
     */
    public void validateTradableBill(
        BillRecord bill,
        String expectedCdType,
        LocalDate minMaturityAfter,
        boolean allowProcessing,
        String expectedSubrange,
        BigDecimal expectedAmount
    ) {
        if (bill == null) {
            throw new BusinessValidationException("BILL_NOT_FOUND", "票据包不存在");
        }
        if (!"ME02".equals(bill.getMediaCode())) {
            throw new BusinessValidationException(
                "BILL_MEDIA_INVALID",
                "仅支持电票（ME02）办理交易业务：" + bill.getPackageNo()
            );
        }
        if (bill.getSettledFlag() != null && bill.getSettledFlag() != 0) {
            throw new BusinessValidationException(
                "BILL_ALREADY_SETTLED",
                "票据已结清，不允许发起交易：" + bill.getPackageNo()
            );
        }
        if (bill.getOverdueFlag() != null && bill.getOverdueFlag() != 0) {
            throw new BusinessValidationException(
                "BILL_OVERDUE",
                "票据已逾期，不允许发起交易：" + bill.getPackageNo()
            );
        }
        if ((bill.getFrozenFlag() != null && bill.getFrozenFlag() != 0)
            || (bill.getStopPaymentFlag() != null && bill.getStopPaymentFlag() != 0)
            || (bill.getRiskStatus() != null
                && !bill.getRiskStatus().isEmpty()
                && !"RS00".equals(bill.getRiskStatus()))) {
            throw new BusinessValidationException(
                "BILL_RISK_RESTRICTED",
                "票据存在冻结、止付或风险标记，不允许发起交易：" + bill.getPackageNo()
            );
        }
        if ("EM01".equals(bill.getTransferabilityMark())) {
            throw new BusinessValidationException(
                "BILL_NON_TRANSFERABLE",
                "票据带有不得转让标记（EM01），不允许发起交易：" + bill.getPackageNo()
            );
        }
        boolean circulationOk = "可流通".equals(bill.getCirculationFlag())
            || (allowProcessing && "处理中".equals(bill.getCirculationFlag()));
        if (!"已收票".equals(bill.getBillStatus()) || !circulationOk) {
            throw new BusinessValidationException(
                "BILL_STATE_INVALID",
                "票据必须处于已收票且可流通状态：" + bill.getPackageNo()
                    + "（当前 " + bill.getBillStatus() + "/" + bill.getCirculationFlag() + "）"
            );
        }
        if (expectedCdType != null && !expectedCdType.isEmpty()
            && bill.getBillType() != null && !expectedCdType.equals(bill.getBillType())) {
            throw new BusinessValidationException(
                "BILL_TYPE_MISMATCH",
                "票据种类与报价不一致：" + bill.getPackageNo()
                    + " 实际 " + bill.getBillType() + "，报文 " + expectedCdType
            );
        }
        if (minMaturityAfter != null && bill.getDueDate() != null
            && !bill.getDueDate().isAfter(minMaturityAfter)) {
            throw new BusinessValidationException(
                "BILL_MATURITY_INVALID",
                "票据到期日 " + bill.getDueDate() + " 必须晚于结算日 " + minMaturityAfter
            );
        }
        if (expectedSubrange != null && !expectedSubrange.isEmpty()
            && !"0".equals(expectedSubrange)
            && bill.getRangeStartNo() != null && bill.getRangeEndNo() != null) {
            String actualRange = defaultRange(bill);
            if (!actualRange.equals(expectedSubrange)) {
                throw new BusinessValidationException(
                    "BILL_SUBRANGE_MISMATCH",
                    "票据子票区间与持票主档不一致（票据交易暂不支持分包发起）：" + bill.getPackageNo()
                        + " 实际 " + actualRange + "，报文 " + expectedSubrange
                );
            }
        }
        if (expectedAmount != null && bill.getFaceAmount() != null) {
            if (expectedAmount.signum() <= 0
                || bill.getFaceAmount().compareTo(expectedAmount) != 0) {
                throw new BusinessValidationException(
                    "BILL_AMOUNT_MISMATCH",
                    "票据金额与持票主档不一致（暂不支持分包发起）：" + bill.getPackageNo()
                        + " 实际 " + bill.getFaceAmount() + "，报文 " + expectedAmount
                );
            }
        }
    }

    /**
     * 解析指定机构参与者名下的可用交易员用户 ID（供前端发起交易报文时自动填充）。
     *
     * @param branchCode 9 位机构参与者代码。
     * @return 该机构下首个 ACTIVE 交易员 ID；未查到时回退默认交易员代码。
     */
    public String resolveActiveTrader(String branchCode) {
        if (branchCode != null && !branchCode.trim().isEmpty()) {
            List<BranchTraderRecord> traders = subjectMapper.findTraders();
            if (traders != null) {
                for (BranchTraderRecord trader : traders) {
                    if (branchCode.equals(trader.getParticipantCode())
                        && "ACTIVE".equals(trader.getUserStatus())
                        && trader.getUserId() != null
                        && !trader.getUserId().trim().isEmpty()) {
                        return trader.getUserId().trim();
                    }
                }
            }
        }
        if (properties.getParticipantB().getParticipantCode().equals(branchCode)) {
            return "TRADER2";
        }
        return "TRADER1";
    }

    /**
     * 按票交所标准收益率公式计算年化收益率（中间精度 12 位，结果四舍五入至 6 位小数）。
     *
     * @param numerator 分子金额（如票面总额或到期结算金额 SetAmt2）。
     * @param denominator 分母金额（首期结算金额 SetAmt）。
     * @param tenorDays 计息天数。
     * @param fallbackRate 分母或天数非正时的回退利率。
     * @return 6 位小数年化收益率。
     */
    public BigDecimal computeYieldRate(
        BigDecimal numerator,
        BigDecimal denominator,
        int tenorDays,
        BigDecimal fallbackRate
    ) {
        if (numerator == null || denominator == null
            || denominator.signum() <= 0 || tenorDays <= 0) {
            return fallbackRate == null
                ? BigDecimal.ZERO.setScale(6, BigDecimal.ROUND_HALF_UP)
                : fallbackRate.setScale(6, BigDecimal.ROUND_HALF_UP);
        }
        return numerator.divide(denominator, 12, BigDecimal.ROUND_HALF_UP)
            .subtract(BigDecimal.ONE)
            .multiply(BigDecimal.valueOf(360))
            .divide(BigDecimal.valueOf(tenorDays), 6, BigDecimal.ROUND_HALF_UP);
    }

    /**
     * 保存`saveBills`记录，并在写入前补齐业务案例、报文实例和状态关联。
     *
     * <p>实现要点：把新建记录写入数据库并保留业务关联。
     *
     * @param objectType 关联业务对象类型。
     * @param objectId 关联业务对象主键。
     * @param bills 待处理的b集合。
     * @param status 需要写入或查询的业务状态。
     */
    public void saveBills(
        String objectType,
        Long objectId,
        List<BillRecord> bills,
        String status
    ) {
        for (BillRecord bill : bills) {
            tradeFamilyMapper.insertTradeBill(
                instrument(objectType, objectId, bill, new TradeBillDetail(), status)
            );
        }
    }

    /**
     * 按报文明细解析票据包号和区间，并返回对应的当前票据记录。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param view view对象，类型为 `BusinessMapperView`，作为“billsFor”处理的输入。
     *
     * @return 返回票据记录结果列表；空集合表示查询成功但无匹配记录。
     */
    public List<BillRecord> billsFor(ParsedXmlMessage request, BusinessMapperView view) {
        List<BillRecord> bills = new ArrayList<BillRecord>();
        for (TradeBillDetail detail : request.getTradeBills()) {
            BillRecord bill = view.findBillForUpdate(detail.getPackageNo());
            if (bill == null) {
                throw new BusinessValidationException(
                    "BILL_NOT_FOUND",
                    "票据包不存在：" + detail.getPackageNo()
                );
            }
            bills.add(bill);
        }
        return bills;
    }

    /**
     * 生成`confirm`业务确认，并保存原申请与处理结果关系。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param businessId 业务对象主键。
     * @param businessType 票据业务类型或报文业务类别。
     * @param note 业务处理说明或审批意见。
     *
     * @return 返回读取、创建或更新后的 `MessageRecord` 记录。
     */
    public MessageRecord confirm(
        MessageRecord source,
        ParsedXmlMessage request,
        String businessId,
        String businessType,
        String note
    ) {
        return confirmTo(
            source,
            request,
            businessId,
            businessType,
            note,
            senderChannelFor(source)
        );
    }

    /**
     * 生成`confirmTo`业务确认，并保存原申请与处理结果关系。
     *
     * <p>实现要点：保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param businessId 业务对象主键。
     * @param businessType 票据业务类型或报文业务类别。
     * @param note 业务处理说明或审批意见。
     * @param receiverChannel 接收报文的参与机构渠道代码。
     *
     * @return 返回读取、创建或更新后的 `MessageRecord` 记录。
     */
    public MessageRecord confirmTo(
        MessageRecord source,
        ParsedXmlMessage request,
        String businessId,
        String businessType,
        String note,
        String receiverChannel
    ) {
        boolean internal = properties.isInternalSimulatedTarget(receiverChannel);
        String messageId = messageIdService.nextExchangeMessageId();
        MessageRecord confirmation = messageRecorder.recordGenerated(
            "CES.010.002",
            xmlWriter.ces010(
                messageId,
                LocalDateTime.now(clock),
                request.getMessageId(),
                request.getMessageCreatedAt(),
                properties.getSuccessCode(),
                note,
                businessId,
                businessType
            ),
            headerFactory.outgoing(
                "CES.010.002",
                messageId,
                properties.getExchangeChannelCode(),
                receiverChannel,
                receiverChannel,
                properties.getExchangeChannelCode(),
                "D"
            ),
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            source.getBusinessCaseId(),
            "EXCHANGE",
            logicalDirectionTo(receiverChannel),
            internal ? "COMPLETED" : "GENERATED"
        );
        if (!internal) {
            outboxService.enqueueToA(confirmation, 1);
        }
        return confirmation;
    }

    /**
     * 处理`fail`的拒绝、撤销、回滚或状态恢复分支。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param businessId 业务对象主键。
     * @param businessType 票据业务类型或报文业务类别。
     * @param code 业务或协议结果代码。
     * @param reason 拒绝、失败或状态恢复原因。
     *
     * @return 返回读取、创建或更新后的 `MessageRecord` 记录。
     */
    public MessageRecord fail(
        MessageRecord source,
        ParsedXmlMessage request,
        String businessId,
        String businessType,
        String code,
        String reason
    ) {
        return failTo(
            source,
            request,
            businessId,
            businessType,
            code,
            reason,
            senderChannelFor(source)
        );
    }

    /**
     * 处理`failTo`的拒绝、撤销、回滚或状态恢复分支。
     *
     * <p>实现要点：按业务键或乐观锁版本更新记录，并根据受影响行数判断并发冲突；保存报文实例、父子关系或业务案例关联，形成可追踪证据；登记下行 Outbox 任务并记录目标渠道、幂等键和报文字节。
     *
     * @param source 已持久化的原始报文实例，提供追踪号和业务上下文。
     * @param request 已通过协议解析并进入业务层的统一请求字段。
     * @param businessId 业务对象主键。
     * @param businessType 票据业务类型或报文业务类别。
     * @param code 业务或协议结果代码。
     * @param reason 拒绝、失败或状态恢复原因。
     * @param receiverChannel 接收报文的参与机构渠道代码。
     *
     * @return 返回读取、创建或更新后的 `MessageRecord` 记录。
     */
    public MessageRecord failTo(
        MessageRecord source,
        ParsedXmlMessage request,
        String businessId,
        String businessType,
        String code,
        String reason,
        String receiverChannel
    ) {
        boolean internal = properties.isInternalSimulatedTarget(receiverChannel);
        String messageId = messageIdService.nextExchangeMessageId();
        MessageRecord confirmation = messageRecorder.recordGenerated(
            "CES.010.002",
            xmlWriter.ces010(
                messageId,
                LocalDateTime.now(clock),
                request.getMessageId(),
                request.getMessageCreatedAt(),
                properties.getFailureCode(),
                code + ": " + reason,
                businessId,
                businessType
            ),
            headerFactory.outgoing(
                "CES.010.002",
                messageId,
                properties.getExchangeChannelCode(),
                receiverChannel,
                receiverChannel,
                properties.getExchangeChannelCode(),
                "D"
            ),
            source.getCorrelationId(),
            source.getId(),
            source.getId(),
            source.getBusinessCaseId(),
            "EXCHANGE",
            logicalDirectionTo(receiverChannel),
            internal ? "COMPLETED" : "GENERATED"
        );
        if (!internal) {
            outboxService.enqueueToA(confirmation, 1);
        }
        messageMapper.markProcessed(
            source.getId(),
            "REJECTED",
            code,
            properties.getFailureCode(),
            source.getBusinessCaseId()
        );
        return confirmation;
    }

    /**
     * 把票据主档转换为交易关系记录，供报价、成交和清算共同引用。
     *
     * <p>实现要点：按 0.01 元标准金额和包含端点的子票区间规则处理金融数值。
     *
     * @param objectType 关联业务对象类型。
     * @param objectId 关联业务对象主键。
     * @param bill 票据对象，类型为 `BillRecord`，作为“instrument”处理的输入。
     * @param detail detail对象，类型为 `TradeBillDetail`，作为“instrument”处理的输入。
     * @param status 需要写入或查询的业务状态。
     *
     * @return 返回读取、创建或更新后的 `TradeBillRecord` 记录。
     */
    public TradeBillRecord instrument(
        String objectType,
        Long objectId,
        BillRecord bill,
        TradeBillDetail detail,
        String status
    ) {
        TradeBillRecord record = new TradeBillRecord();
        record.setTradeObjectType(objectType);
        record.setTradeObjectId(objectId);
        record.setPackageNo(bill.getPackageNo());
        record.setSubrange(detail.getSubrange() == null
            ? defaultRange(bill) : detail.getSubrange());
        record.setBillType(bill.getBillType());
        record.setMediaCode(bill.getMediaCode());
        record.setFaceAmount(detail.getFaceAmount() == null
            ? bill.getFaceAmount() : detail.getFaceAmount());
        record.setStandardAmount(detail.getStandardAmount() == null
            ? bill.getStandardAmount() : detail.getStandardAmount());
        record.setIssueDate(bill.getIssueDate());
        record.setDueDate(detail.getDueDate() == null ? bill.getDueDate() : detail.getDueDate());
        record.setMaturityDate(detail.getMaturityDate() == null
            ? bill.getDueDate() : detail.getMaturityDate());
        record.setDiscountDate(detail.getDiscountDate());
        record.setTenorDays(detail.getTenorDays());
        record.setSecondTenorDays(detail.getSecondTenorDays());
        record.setPayInterest(detail.getPayInterest());
        record.setSecondPayInterest(detail.getSecondPayInterest());
        record.setSettlementAmount(detail.getSettlementAmount() != null
            ? detail.getSettlementAmount()
            : (detail.getPayInterest() != null
                ? record.getFaceAmount().subtract(detail.getPayInterest())
                : null));
        record.setSecondSettlementAmount(detail.getSecondSettlementAmount());
        record.setIsDiscount(detail.getIsDiscount());
        record.setIsAllopatric(detail.getIsAllopatric());
        record.setIsMeetPolicy(detail.getIsMeetPolicy());
        record.setImgInfoJson(detail.getImgInfoJson());
        record.setInstrumentStatus(status);
        return record;
    }

    /**
     * 确定票据完整子票区间（包含起止端点，不再截断为前 10 份）。
     *
     * @param bill 票据主档记录。
     * @return 12 位起止序号格式的子票区间；无区间序号时返回 "0"。
     */
    public String defaultRange(BillRecord bill) {
        if (bill.getRangeStartNo() == null) {
            return "0";
        }
        long end = bill.getRangeEndNo() == null ? bill.getRangeStartNo() : bill.getRangeEndNo();
        return String.format("%012d,%012d", bill.getRangeStartNo(), end);
    }

    /**
     * `TradeSupportService` 的内嵌 `BusinessMapperView` 接口契约，用于把相关配置、请求或结果字段组织在所属类型的作用域内。
     *
     * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
     * <p><b>结构说明：</b>核心协作者/状态字段包括 无持久字段；主要入口包括 `findBillForUpdate`。
     * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
     */
    public interface BusinessMapperView {
        BillRecord findBillForUpdate(String packageNo);
    }
}
