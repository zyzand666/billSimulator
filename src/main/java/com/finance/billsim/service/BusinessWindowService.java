package com.finance.billsim.service;

import com.finance.billsim.config.BusinessWindowPolicy;
import com.finance.billsim.domain.TradeClickQuoteRecord;
import com.finance.billsim.domain.TradeQuoteRecord;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import com.finance.billsim.persistence.mapper.TradeMapper;
import com.finance.billsim.protocol.ParsedXmlMessage;
import org.springframework.beans.factory.annotation.Autowired;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * NES 报文发起时间窗口与节假日校验。
 *
 * <p><b>职责契约：</b>按附录 1“上行报文时序控制”和报文处理规则，在业务处理器之前
 * 拦截日终、截止时点后和节假日不可发起的报文；不修改任何业务状态。
 * <p><b>结构说明：</b>日间处理窗口和结算截止时点来自 {@link BusinessWindowPolicy}，
 * 页面修改后立即生效；默认日间窗口 08:00-17:30，默认截止时点 17:00。节假日以
 * CCM.001 日历为准，周末始终视为非营业日；FOP 在节假日可发起，DVP 不可。
 * <p><b>关键不变量：</b>拒绝信息必须带出实际生效的时段，便于联调定位；时间参数缺省时
 * 使用策略默认值。
 */
@Service
public class BusinessWindowService {
    private static final Set<String> OPERATING_STAGE_CODES = new HashSet<String>(Arrays.asList(
        "NES.001.001",
        "NES.002.001",
        "NES.003.001",
        "NES.004.001",
        "NES.005.001",
        "NES.006.001",
        "NES.007.001",
        "NES.008.001",
        "NES.009.001",
        "NES.010.001",
        "NES.011.001",
        "NES.012.001",
        "NES.013.001",
        "NES.014.001",
        "NES.015.001",
        "NES.016.001",
        "CIM.002.002",
        "CIM.004.002",
        "CIM.023.001",
        "CIM.024.001",
        "CIM.031.001",
        "CIM.032.001",
        "CCM.009.002",
        "CCM.010.002",
        "MEM.006.001",
        "MEM.008.001",
        "MEM.011.001",
        "PAM.001.001",
        "PAM.002.001",
        "PAM.003.001",
        "CES.001.002",
        "CES.004.002",
        "CES.007.002",
        "CES.011.002",
        "CES.013.002",
        "CES.015.002",
        "CES.017.002",
        "CES.019.002",
        "CES.020.002",
        "CES.022.002",
        "CES.025.002",
        "CES.028.002",
        "CES.030.002",
        "CES.031.002",
        "CES.033.002",
        "CES.035.002",
        "CES.036.002"
    ));

    private static final Set<String> DAYTIME_CODES = new HashSet<String>(Arrays.asList(
        "NES.001.001",
        "NES.002.001",
        "NES.003.001",
        "NES.004.001",
        "NES.005.001",
        "NES.006.001",
        "NES.007.001",
        "NES.008.001",
        "NES.009.001",
        "NES.010.001",
        "NES.011.001",
        "NES.012.001",
        "NES.013.001",
        "NES.014.001",
        "NES.015.001",
        "NES.016.001",
        "CIM.023.001",
        "CIM.024.001",
        "CIM.031.001",
        "CIM.032.001",
        "CCM.009.002",
        "CCM.010.002",
        "MEM.006.001",
        "MEM.008.001",
        "MEM.011.001",
        "PAM.001.001",
        "PAM.002.001",
        "PAM.003.001",
        "CES.001.002",
        "CES.004.002",
        "CES.007.002",
        "CES.011.002",
        "CES.013.002",
        "CES.015.002",
        "CES.017.002",
        "CES.019.002",
        "CES.020.002",
        "CES.022.002",
        "CES.025.002",
        "CES.028.002",
        "CES.030.002",
        "CES.031.002",
        "CES.033.002",
        "CES.035.002",
        "CES.036.002"
    ));

    private static final Set<String> CUTOFF_CODES = new HashSet<String>(Arrays.asList(
        "NES.007.001",
        "NES.008.001",
        "NES.011.001",
        "NES.013.001",
        "NES.016.001",
        "CES.001.002",
        "CES.004.002",
        "CES.007.002",
        "CES.011.002",
        "CES.020.002",
        "CES.022.002",
        "CES.028.002",
        "CES.030.002",
        "CES.033.002",
        "CES.035.002"
    ));

    private static final Set<String> DVP_HOLIDAY_CODES = new HashSet<String>(Arrays.asList(
        "NES.007.001",
        "NES.008.001",
        "NES.011.001",
        "NES.013.001",
        "NES.016.001",
        "CES.001.002",
        "CES.004.002",
        "CES.007.002",
        "CES.011.002",
        "CES.020.002",
        "CES.022.002",
        "CES.028.002",
        "CES.030.002",
        "CES.033.002",
        "CES.035.002"
    ));

    private final BusinessDateService businessDateService;
    private final BusinessDateProvider businessDateProvider;
    private final BusinessCalendarService calendarService;
    private final BusinessWindowPolicy windowPolicy;
    private final Clock clock;
    private final TradeMapper tradeMapper;
    private final TradeFamilyMapper tradeFamilyMapper;

    public BusinessWindowService(
        BusinessDateService businessDateService,
        BusinessDateProvider businessDateProvider,
        BusinessCalendarService calendarService,
        BusinessWindowPolicy windowPolicy,
        Clock clock
    ) {
        this(businessDateService, businessDateProvider, calendarService, windowPolicy, clock, null, null);
    }

    @Autowired
    public BusinessWindowService(
        BusinessDateService businessDateService,
        BusinessDateProvider businessDateProvider,
        BusinessCalendarService calendarService,
        BusinessWindowPolicy windowPolicy,
        Clock clock,
        TradeMapper tradeMapper,
        TradeFamilyMapper tradeFamilyMapper
    ) {
        this.businessDateService = businessDateService;
        this.businessDateProvider = businessDateProvider;
        this.calendarService = calendarService;
        this.windowPolicy = windowPolicy;
        this.clock = clock;
        this.tradeMapper = tradeMapper;
        this.tradeFamilyMapper = tradeFamilyMapper;
    }

    /**
     * 校验报文是否处于允许发起的时间窗口。
     */
    public void validate(String messageCode, ParsedXmlMessage request) {
        if (OPERATING_STAGE_CODES.contains(messageCode)) {
            String status = businessDateService.currentStatus();
            if (status != null && !"SS00".equals(status)) {
                throw new BusinessValidationException(
                    "SYSTEM_NOT_IN_OPERATING_STAGE",
                    messageCode + " 只能在票交所营业阶段（SS00）发起，当前系统状态 " + status
                );
            }
        }
        boolean exemptFromSettlement = isFopOrNonSettlement(messageCode, request);
        boolean cutoffCode = (CUTOFF_CODES.contains(messageCode) && !exemptFromSettlement)
            || ("NES.012.001".equals(messageCode)
                && "BC14".equals(request.getBusinessCategory()));
        if (cutoffCode) {
            LocalTime cutoff = windowPolicy.cutoffFor(messageCode);
            if (LocalDateTime.now(clock).toLocalTime().isAfter(cutoff)) {
                throw new BusinessValidationException(
                    "MESSAGE_AFTER_SETTLEMENT_CUTOFF",
                    messageCode + " 只能在结算指令截止时点 "
                        + BusinessWindowPolicy.format(cutoff) + " 前发起，当前 "
                        + BusinessWindowPolicy.format(
                            LocalDateTime.now(clock).toLocalTime()
                        )
                );
            }
        }
        if (DAYTIME_CODES.contains(messageCode)) {
            LocalTime now = LocalDateTime.now(clock).toLocalTime();
            BusinessWindowPolicy.WindowRange window = windowPolicy.getDaytimeWindow();
            LocalTime start = window != null
                ? window.getStart()
                : windowPolicy.getDaytimeStart();
            LocalTime end = window != null
                ? window.getEnd()
                : windowPolicy.getDaytimeEnd();
            if (now.isBefore(start) || now.isAfter(end)) {
                String windowText = window != null
                    ? window.formatText()
                    : windowPolicy.daytimeWindowText();
                throw new BusinessValidationException(
                    "MESSAGE_OUTSIDE_DAYTIME_WINDOW",
                    messageCode + " 只能在票交所日间处理阶段 "
                        + windowText + " 发起，当前 "
                        + BusinessWindowPolicy.format(now)
                );
            }
        }
        if (DVP_HOLIDAY_CODES.contains(messageCode)
            && calendarService.isHoliday(businessDateProvider.currentDate())
            && !exemptFromSettlement) {
            throw new BusinessValidationException(
                "DVP_ON_HOLIDAY",
                messageCode + " 的 DVP 结算不能在节假日发起"
            );
        }
    }

    /**
     * 判断报文是否使用 FOP 线下清算或不涉及资金结算（如对话报价终止 RecCmd=1，或应答原单为 ST02）。
     */
    private boolean isFopOrNonSettlement(String messageCode, ParsedXmlMessage request) {
        if (request == null) {
            return false;
        }
        if ("ST02".equals(request.getSettlementMode())
            || "ST02".equals(request.getTradeSetMode())) {
            return true;
        }
        if ("CES.011.002".equals(messageCode)) {
            if ("1".equals(request.getResponseCommand())) {
                return true;
            }
            if (tradeMapper != null) {
                TradeQuoteRecord quote = null;
                if (request.getOriginalMessageId() != null && !request.getOriginalMessageId().isEmpty()) {
                    quote = tradeMapper.findQuoteByForwardMessageId(request.getOriginalMessageId());
                }
                if (quote == null && request.getQuoteId() != null && !request.getQuoteId().isEmpty()) {
                    quote = tradeMapper.findQuoteByQuoteId(request.getQuoteId());
                }
                if (quote != null && "ST02".equals(quote.getSettlementMode())) {
                    return true;
                }
            }
        }
        if ("CES.030.002".equals(messageCode) && tradeFamilyMapper != null
            && request.getQuoteId() != null && !request.getQuoteId().isEmpty()) {
            TradeClickQuoteRecord clickQuote =
                tradeFamilyMapper.findClickQuoteByQuoteId(request.getQuoteId());
            if (clickQuote != null && "ST02".equals(clickQuote.getSettlementMode())) {
                return true;
            }
        }
        return false;
    }
}
