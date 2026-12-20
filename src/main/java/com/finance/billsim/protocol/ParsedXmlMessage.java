package com.finance.billsim.protocol;

import com.finance.billsim.domain.PublicControlExtensionInfo;
import com.finance.billsim.domain.TradeBillDetail;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.Data;

/**
 * NES/CES 等业务报文解析后的统一传输对象。
 *
 * <p><b>职责契约：</b>协议边界：字段解析和生成必须服从 191 字节传输头、方向 XSD、XML 安全限制和字段基数；本类不得绕过统一入站校验直接调用业务处理器。
 * <p><b>结构说明：</b>协议处理入口/辅助操作包括 `getParticipant`、`setParticipant`；格式错误必须转换为统一协议异常。
 * <p><b>关键不变量：</b>长度、摘要、XSD、命名空间和外部实体限制必须先于业务字段使用。
 */
@Data
public class ParsedXmlMessage {
    private String messageId;
    private LocalDateTime messageCreatedAt;
    private String originalMessageId;
    private LocalDateTime originalMessageCreatedAt;
    private String mbrId;
    private String mbrPk;
    private String queryInitiatorChannelCode;
    private String queryInitiatorParticipantCode;
    private String queryResponderChannelCode;
    private String queryResponderParticipantCode;
    private LocalDate queryDate;
    private String queryId;
    private String queryContent;
    private String billQueryType;
    private LocalDate billQueryDate;
    private LocalDate replyDate;
    private String replyId;
    private String replyContent;
    private String processingResultCode;
    private String actionType;
    private String processMessage;
    private String certificateChangeType;
    private String participantSignature;
    private String exchangeSignature;
    private String proxySignatureCode;
    private String enterpriseSignature;
    private String tradeBillBehavior;
    private String tradeBillBehaviorSeq;
    private LocalDate tradeRegistrationDate;
    private String tradeRegistrationType;
    private BigDecimal tradeAmount;
    private String tradeMode;
    private String tradeVerified;
    private String tradeNotes;
    private ParticipantReference tradeRegistrant;
    private ParticipantReference tradeBuyer;
    private ParticipantReference tradeSeller;
    private ParticipantReference tradeQueryParty;
    private List<TradeContractInfo> tradeContracts =
        new ArrayList<TradeContractInfo>();
    private List<TradeInvoiceInfo> tradeInvoices =
        new ArrayList<TradeInvoiceInfo>();
    private List<TradeOtherVoucherInfo> tradeOtherVouchers =
        new ArrayList<TradeOtherVoucherInfo>();
    private LocalDate systemDate;
    private String systemStatus;
    private String endorserChannelCode;
    private String endorserParticipantIdentifier;
    private String endorseeChannelCode;
    private String endorseeParticipantIdentifier;
    private String drawerChannelCode;
    private String drawerParticipantIdentifier;
    private String acceptorChannelCode;
    private String acceptorParticipantIdentifier;
    private String payeeChannelCode;
    private String payeeParticipantIdentifier;
    private String guaranteedPartyChannelCode;
    private String guaranteedPartyParticipantIdentifier;
    private String guarantorChannelCode;
    private String guarantorParticipantIdentifier;
    private String pledgorChannelCode;
    private String pledgorParticipantIdentifier;
    private String pledgeeChannelCode;
    private String pledgeeParticipantIdentifier;
    private String discountApplicantChannelCode;
    private String discountApplicantParticipantIdentifier;
    private String discountInvestorChannelCode;
    private String discountInvestorParticipantIdentifier;
    private String creditEnhancerChannelCode;
    private String creditEnhancerParticipantIdentifier;
    private String enhancedPartyChannelCode;
    private String enhancedPartyParticipantIdentifier;
    private String paymentApplicantChannelCode;
    private String paymentApplicantParticipantIdentifier;
    private String paymentApplicantSocCode;
    private String paymentPayerChannelCode;
    private String paymentPayerParticipantIdentifier;
    private String paymentPayerSocCode;
    private String paymentReceiverChannelCode;
    private String paymentReceiverParticipantIdentifier;
    private String paymentReceiverSocCode;
    private String applicantChannelCode;
    private String applicantParticipantIdentifier;
    private String applicantSocCode;
    private String paymentAccountName;
    private String paymentAccountNo;
    private String paymentOpenBranchId;
    private String packageNo;
    private String subrange;
    private BigDecimal packageAmount;
    private BigDecimal standardAmount;
    private LocalDate businessDate;
    private String businessCategory;
    private String transferabilityMark;
    private String billType;
    private String billSource;
    private String mediaCode;
    private LocalDate issueDate;
    private LocalDate dueDate;
    private String splitFlag;
    private String unconditionalCommitmentMark;
    private String signerChannelCode;
    private String signerParticipantIdentifier;
    private String signUpMark;
    private String signUpCode;
    private String signUpNote;
    private String signUpUnconditionalCommitmentMark;
    private String signUpBatchNo;
    private BigDecimal creditAmount;
    private String registrationType;
    private LocalDate freezeDate;
    private BigDecimal discountRate;
    private BigDecimal discountInterest;
    private LocalDate redemptionOpenDate;
    private LocalDate redemptionDueDate;
    private BigDecimal redemptionRate;
    private BigDecimal redemptionInterest;
    private String settlementMode;
    private String clearingType;
    private LocalDate settlementDate;
    private BigDecimal settlementAmount;
    private String quoteId;
    private String quoteOperation;
    private String tradeBusinessType;
    private String tradeDirection;
    private String selfBranch;
    private String selfUser;
    private String counterpartyBranch;
    private String counterpartyUser;
    private String tradeCdType;
    private String tradeCdMedia;
    private Integer draftNumber;
    private BigDecimal tradeSumAmount;
    private Integer tradeTenorDays;
    private String partialDeal;
    private String quoteTime;
    private String settlementSpeed;
    private String tradeClearType;
    private String latestSetTime;
    private String tradeSetMode;
    private BigDecimal tradeSetAmount;
    private LocalDate tradeSetDate;
    private BigDecimal tradeRate;
    private BigDecimal payInterest;
    private BigDecimal yieldRate;
    private LocalDate tradeDueDate;
    private LocalDate maturityDate;
    private String responseBranch;
    private String responseUser;
    private String responseCommand;
    private String responseProductId;
    private String counterpartyProductId;
    private String requestId;
    private LocalDate requestDate;
    private String modificationCount;
    private String sendRange;
    private List<String> sendUsers = new ArrayList<String>();
    private String productId;
    private String minimumTenorCode;
    private String maximumTenorCode;
    private String tradeCounterpartyType;
    private String acceptType;
    private String acceptingBranchType;
    private String notes;
    private String anonymousFlag;
    private String tradeScope;
    private String quoteRelationId;
    private String forwardNumber;
    private String paymentConfirmation;
    private Integer tenorDaysBegin;
    private Integer tenorDaysEnd;
    private LocalDate dueDateBegin;
    private LocalDate dueDateEnd;
    private BigDecimal minimumBillAmount;
    private Integer tenorAverageDays;
    private String clearMode;
    private String acceptCode;
    private String acceptingBranchCode;
    private String creditEnhancerType;
    private String creditEnhancerCode;
    private String dealId;
    private String tradeType;
    private String quoteStatus;
    private String dealStatus;
    private LocalDate secondSettlementDate;
    private BigDecimal secondSettlementAmount;
    private BigDecimal buyAmount;
    private BigDecimal secondTradeRate;
    private BigDecimal secondPayInterest;
    private String selectType;
    private String packSeq;
    private String applyId;
    private String actType;
    private String applyRelId;
    private String confirmUserId;
    private String voidNote;
    private String billAmount;
    private Integer billNumber;
    private List<TradeBillDetail> tradeBills = new ArrayList<TradeBillDetail>();
    private List<TradeBillDetail> addBills = new ArrayList<TradeBillDetail>();
    private List<TradeBillDetail> deleteBills = new ArrayList<TradeBillDetail>();
    private String freeFormatSenderChannelCode;
    private String freeFormatSenderParticipantCode;
    private String freeFormatReceiverChannelCode;
    private String freeFormatReceiverParticipantCode;
    private String freeFormatContent;
    private String freeFormatAttachment;
    private String freeFormatFileSuffix;
    private List<PublicControlExtensionInfo> freeFormatExtensions =
        new ArrayList<PublicControlExtensionInfo>();
    private Map<ParticipantRole, ParticipantReference> participants =
        new LinkedHashMap<ParticipantRole, ParticipantReference>();
    private Map<String, String> extensions = new LinkedHashMap<String, String>();
    private String mainBodyXml;

    /**
     * 读取参与者，供当前业务判断或响应组装使用。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param role 报文参与者业务角色。
     *
     * @return 返回 `ParticipantReference` 类型的处理结果。
     */
    public ParticipantReference getParticipant(ParticipantRole role) {
        return participants.get(role);
    }

    /**
     * 按参与者角色保存解析后的主体引用，供主体门禁和业务路由读取。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param role 报文参与者业务角色。
     * @param participant 参与者对象，类型为 `ParticipantReference`，作为“setParticipant”处理的输入。
     */
    public void setParticipant(ParticipantRole role, ParticipantReference participant) {
        if (participant == null) {
            participants.remove(role);
        } else {
            participants.put(role, participant);
        }
    }

}
