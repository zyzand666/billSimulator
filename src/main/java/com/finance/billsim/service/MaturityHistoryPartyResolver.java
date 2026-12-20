package com.finance.billsim.service;

import com.finance.billsim.domain.CollectionRecord;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.DiscountRedemptionRecord;
import com.finance.billsim.domain.EndorsementRecord;
import com.finance.billsim.domain.GuaranteeRecord;
import com.finance.billsim.domain.HistoryPartyInfo;
import com.finance.billsim.domain.HistoryPartyPair;
import com.finance.billsim.domain.PaymentRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.domain.PledgeReleaseRecord;
import com.finance.billsim.domain.RecourseRecord;
import com.finance.billsim.domain.RecourseSettlementRecord;
import com.finance.billsim.domain.RediscountApplyRecord;
import com.finance.billsim.domain.TradeDealRecord;
import com.finance.billsim.persistence.mapper.ApprovalMapper;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.DiscountMapper;
import com.finance.billsim.persistence.mapper.FileMapper;
import com.finance.billsim.persistence.mapper.PaymentMapper;
import com.finance.billsim.persistence.mapper.RecourseMapper;
import com.finance.billsim.persistence.mapper.RediscountMapper;
import com.finance.billsim.persistence.mapper.TradeFamilyMapper;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 解析承兑到期票据历史行为文件中的申请人和应答人。
 *
 * <p><b>职责契约：</b>业务边界：按事件类型和业务案例关联业务表取得真实参与方；
 * 无法解析时返回空参与方，不把出票人/承兑人硬编码到所有历史行为。
 * <p><b>结构说明：</b>核心协作者包括文件、业务、审批、贴现、付款和追索 Mapper；
 * 主要入口是 `resolve` 和 `party`。
 * <p><b>关键不变量：</b>字段 11/19 必须使用直接业务主体参与者代码；非直接业务主体信息
 * 只在命中企业客户主数据时填写；票交所事件没有申请/应答方时保持为空。
 */
@Service
public class MaturityHistoryPartyResolver {
    private static final String DIST_TYPE_TICKET = "DT01";
    private static final String DIST_TYPE_BANK = "DT02";

    private final FileMapper fileMapper;
    private final BusinessMapper businessMapper;
    private final ApprovalMapper approvalMapper;
    private final DiscountMapper discountMapper;
    private final PaymentMapper paymentMapper;
    private final RecourseMapper recourseMapper;
    private final TradeFamilyMapper tradeFamilyMapper;
    private final RediscountMapper rediscountMapper;
    private final ThreadLocal<BatchCache> batchCacheHolder = new ThreadLocal<BatchCache>();

    private static final class BatchCache {
        int depth = 1;
        final Map<String, String> partyChannelCache = new HashMap<String, String>();
        final Map<String, Map<String, Object>> enterpriseCache =
            new HashMap<String, Map<String, Object>>();
    }

    /**
     * 开启当前线程的批处理参与方查找缓存（可重入），消除批量生成 10-7 文件时的重复企业/渠道反查。
     */
    public void beginBatchCache() {
        BatchCache existing = batchCacheHolder.get();
        if (existing != null) {
            existing.depth += 1;
        } else {
            batchCacheHolder.set(new BatchCache());
        }
    }

    /**
     * 关闭当前线程的批处理参与方查找缓存。
     */
    public void endBatchCache() {
        BatchCache existing = batchCacheHolder.get();
        if (existing == null) {
            return;
        }
        existing.depth -= 1;
        if (existing.depth <= 0) {
            batchCacheHolder.remove();
        }
    }

    /**
     * 构造参与方解析服务。
     */
    public MaturityHistoryPartyResolver(
        FileMapper fileMapper,
        BusinessMapper businessMapper,
        ApprovalMapper approvalMapper,
        DiscountMapper discountMapper,
        PaymentMapper paymentMapper,
        RecourseMapper recourseMapper,
        TradeFamilyMapper tradeFamilyMapper,
        RediscountMapper rediscountMapper
    ) {
        this.fileMapper = fileMapper;
        this.businessMapper = businessMapper;
        this.approvalMapper = approvalMapper;
        this.discountMapper = discountMapper;
        this.paymentMapper = paymentMapper;
        this.recourseMapper = recourseMapper;
        this.tradeFamilyMapper = tradeFamilyMapper;
        this.rediscountMapper = rediscountMapper;
    }

    /**
     * 按事件类型解析一条历史行为的申请人和应答人。
     *
     * <p>实现要点：优先按业务案例读取对应业务表；事件没有申请/应答语义时返回空；
     * 无法命中业务表时回退出票人和承兑人。
     *
     * @param row 历史行为行数据。
     *
     * @return 申请人和应答人；无法解析时字段为空。
     */
    public HistoryPartyPair resolve(Map<String, Object> row) {
        String eventType = value(row, "event_type").toUpperCase();
        Long businessCaseId = asLong(row, "business_case_id");
        if (businessCaseId == null) {
            if (isSystemOnlyEvent(eventType)) {
                return new HistoryPartyPair(null, null);
            }
            return fallbackBillParties(row);
        }
        if (eventType.startsWith("REDISCOUNT_")) {
            RediscountApplyRecord apply =
                rediscountMapper.findApplyByBusinessCaseId(businessCaseId);
            if (apply != null) {
                return new HistoryPartyPair(
                    party(null, apply.getRqBranch(), null),
                    party(null, apply.getCpBranch(), null)
                );
            }
            TradeDealRecord deal = tradeFamilyMapper.findDealByBusinessCaseId(businessCaseId);
            if (deal != null) {
                return new HistoryPartyPair(
                    party(null, deal.getSellerBranch(), null),
                    party(null, deal.getBuyerBranch(), null)
                );
            }
        } else if (eventType.startsWith("TRADE_")) {
            TradeDealRecord deal = tradeFamilyMapper.findDealByBusinessCaseId(businessCaseId);
            if (deal != null) {
                return new HistoryPartyPair(
                    party(null, deal.getSellerBranch(), null),
                    party(null, deal.getBuyerBranch(), null)
                );
            }
        }
        if (eventType.contains("ENDORSEMENT")) {
            EndorsementRecord record =
                businessMapper.findEndorsementByBusinessCaseId(businessCaseId);
            if (record != null) {
                return new HistoryPartyPair(
                    party(null, record.getEndorserParticipantCode(),
                        record.getEndorserParticipantIdentifier()),
                    party(record.getEndorseeChannelCode(),
                        record.getEndorseeParticipantCode(),
                        record.getEndorseeParticipantIdentifier())
                );
            }
        } else if (eventType.contains("COLLECTION")) {
            CollectionRecord record =
                approvalMapper.findCollectionByBusinessCaseId(businessCaseId);
            if (record != null) {
                return new HistoryPartyPair(
                    party(record.getDrawerChannelCode(),
                        value(row, "drawer_participant_code"),
                        record.getDrawerParticipantIdentifier()),
                    party(record.getPayeeChannelCode(),
                        record.getPayeeParticipantCode(),
                        record.getPayeeParticipantIdentifier())
                );
            }
        } else if (eventType.contains("PLEDGE_RELEASE")) {
            PledgeReleaseRecord release =
                approvalMapper.findPledgeReleaseByBusinessCaseId(businessCaseId);
            if (release != null) {
                PledgeRecord pledge = release.getPledgeId() == null
                    ? null
                    : approvalMapper.findPledgeById(release.getPledgeId());
                return new HistoryPartyPair(
                    party(release.getApplicantChannelCode(),
                        release.getApplicantParticipantCode(),
                        release.getApplicantParticipantIdentifier()),
                    pledge == null
                        ? null
                        : party(pledge.getPledgorChannelCode(),
                            pledge.getPledgorParticipantCode(),
                            pledge.getPledgorParticipantIdentifier())
                );
            }
        } else if (eventType.contains("PLEDGE")) {
            PledgeRecord record = approvalMapper.findPledgeByBusinessCaseId(businessCaseId);
            if (record != null) {
                return new HistoryPartyPair(
                    party(record.getPledgorChannelCode(),
                        record.getPledgorParticipantCode(),
                        record.getPledgorParticipantIdentifier()),
                    party(record.getPledgeeChannelCode(),
                        record.getPledgeeParticipantCode(),
                        record.getPledgeeParticipantIdentifier())
                );
            }
        } else if (eventType.contains("GUARANTEE")) {
            GuaranteeRecord record =
                approvalMapper.findGuaranteeByBusinessCaseId(businessCaseId);
            if (record != null) {
                return new HistoryPartyPair(
                    party(record.getGuaranteedPartyChannelCode(),
                        record.getGuaranteedPartyParticipantCode(),
                        record.getGuaranteedPartyParticipantIdentifier()),
                    party(record.getGuarantorChannelCode(),
                        record.getGuarantorParticipantCode(),
                        record.getGuarantorParticipantIdentifier())
                );
            }
        } else if (eventType.contains("DISCOUNT_REDEMPTION")) {
            DiscountRedemptionRecord redemption =
                discountMapper.findRedemptionByBusinessCaseId(businessCaseId);
            if (redemption != null) {
                DiscountRecord discount = redemption.getDiscountId() == null
                    ? null
                    : discountMapper.findDiscountById(redemption.getDiscountId());
                return new HistoryPartyPair(
                    party(redemption.getApplicantChannelCode(),
                        redemption.getApplicantParticipantCode(),
                        redemption.getApplicantParticipantIdentifier()),
                    discount == null
                        ? null
                        : party(discount.getApplicantChannelCode(),
                            discount.getApplicantParticipantCode(),
                            discount.getApplicantParticipantIdentifier())
                );
            }
        } else if (eventType.contains("DISCOUNT")) {
            DiscountRecord record = discountMapper.findDiscountByBusinessCaseId(businessCaseId);
            if (record != null) {
                return new HistoryPartyPair(
                    party(record.getApplicantChannelCode(),
                        record.getApplicantParticipantCode(),
                        record.getApplicantParticipantIdentifier()),
                    party(record.getInvestorChannelCode(),
                        record.getInvestorParticipantCode(),
                        record.getInvestorParticipantIdentifier())
                );
            }
        } else if (eventType.contains("PAYMENT") || eventType.contains("PROMPT")) {
            PaymentRecord payment = paymentMapper.findPaymentByBusinessCase(businessCaseId);
            if (payment != null) {
                HistoryPartyInfo payer = paymentParty(
                    payment.getPayerChannelCode(),
                    payment.getPayerParticipantCode(),
                    payment.getPayerSubjectIdentifier(),
                    payment.getPayerSocCode(),
                    payment.getPayerAccountName(),
                    payment.getPayerAccountNo(),
                    payment.getPayerOpenBranchId()
                );
                HistoryPartyInfo receiver = paymentParty(
                    payment.getReceiverChannelCode(),
                    payment.getReceiverParticipantCode(),
                    payment.getReceiverSubjectIdentifier(),
                    payment.getReceiverSocCode(),
                    payment.getReceiverAccountName(),
                    payment.getReceiverAccountNo(),
                    payment.getReceiverOpenBranchId()
                );
                boolean prompt = eventType.contains("PROMPT")
                    || "PROMPT".equalsIgnoreCase(payment.getPaymentType());
                return prompt
                    ? new HistoryPartyPair(receiver, payer)
                    : new HistoryPartyPair(payer, receiver);
            }
        } else if (eventType.contains("RECOURSE")) {
            RecourseSettlementRecord settlement =
                recourseMapper.findSettlementByBusinessCaseId(businessCaseId);
            if (settlement != null) {
                RecourseRecord recourse = settlement.getRecourseId() == null
                    ? null
                    : recourseMapper.findRecourseById(settlement.getRecourseId());
                return new HistoryPartyPair(
                    party(settlement.getApplicantChannelCode(),
                        settlement.getApplicantParticipantCode(),
                        settlement.getApplicantIdentifier()),
                    recourse == null
                        ? null
                        : party(recourse.getRecourserChannelCode(),
                            recourse.getRecourserParticipantCode(),
                            recourse.getRecourserIdentifier())
                );
            }
        } else if (isSystemOnlyEvent(eventType)) {
            return new HistoryPartyPair(null, null);
        }
        return fallbackBillParties(row);
    }

    /**
     * 按渠道、参与者代码和主体识别代码解析参与方，并补齐企业客户明细。
     *
     * <p>实现要点：参与者代码作为字段 11/19 的直接主体代码；主体识别代码命中企业客户时
     * 填写字段 12–17/20–25，并根据票据账户或银行账户设置识别类型。
     *
     * @param channelCode 渠道代码，可为空。
     * @param participantCode 直接业务主体参与者代码。
     * @param identifier 主体识别代码，可为空。
     *
     * @return 参与方信息；全部为空时返回 null。
     */
    public HistoryPartyInfo party(
        String channelCode,
        String participantCode,
        String identifier
    ) {
        String channel = trim(channelCode);
        String participant = trim(participantCode);
        String subject = trim(identifier);
        if (channel.isEmpty() && participant.isEmpty() && subject.isEmpty()) {
            return null;
        }
        HistoryPartyInfo info = new HistoryPartyInfo();
        info.setChannelCode(channel);
        info.setParticipantCode(participant);
        info.setIdentifier(subject);
        if (channel.isEmpty() && (!participant.isEmpty() || !subject.isEmpty())) {
            info.setChannelCode(resolvePartyChannel(participant, subject));
        }
        if (!subject.isEmpty()) {
            Map<String, Object> enterprise =
                resolveEnterpriseParty(info.getChannelCode(), subject);
            if (enterprise != null) {
                info.setChannelCode(firstNonBlank(
                    info.getChannelCode(),
                    value(enterprise, "business_channel_code")
                ));
                info.setNonDirectName(value(enterprise, "customer_name"));
                info.setNonDirectIdentifier(value(enterprise, "soc_code"));
                info.setTicketAccountNo(value(enterprise, "ticket_account_no"));
                info.setBankAccountName(value(enterprise, "bank_account_name"));
                info.setBankAccountNo(value(enterprise, "bank_account_no"));
                info.setOpenBankParticipantCode(normalizeOpenBank(
                    value(enterprise, "open_bank_participant_code")
                ));
                if (!info.getTicketAccountNo().isEmpty()) {
                    info.setDistType(DIST_TYPE_TICKET);
                } else if (!info.getBankAccountNo().isEmpty()) {
                    info.setDistType(DIST_TYPE_BANK);
                }
            }
        }
        return info;
    }

    private String resolvePartyChannel(String participant, String subject) {
        BatchCache cache = batchCacheHolder.get();
        if (cache == null) {
            return trim(fileMapper.findPartyChannel(participant, subject));
        }
        String key = participant + "|" + subject;
        if (cache.partyChannelCache.containsKey(key)) {
            return cache.partyChannelCache.get(key);
        }
        String resolved = trim(fileMapper.findPartyChannel(participant, subject));
        cache.partyChannelCache.put(key, resolved);
        return resolved;
    }

    private Map<String, Object> resolveEnterpriseParty(String channelCode, String subject) {
        BatchCache cache = batchCacheHolder.get();
        if (cache == null) {
            return fileMapper.findEnterpriseParty(channelCode, subject);
        }
        String key = trim(channelCode) + "|" + subject;
        if (cache.enterpriseCache.containsKey(key)) {
            Map<String, Object> cached = cache.enterpriseCache.get(key);
            return cached.isEmpty() ? null : cached;
        }
        Map<String, Object> resolved = fileMapper.findEnterpriseParty(channelCode, subject);
        cache.enterpriseCache.put(
            key,
            resolved == null ? Collections.<String, Object>emptyMap() : resolved
        );
        return resolved;
    }

    /**
     * 使用付款记录中的付款人/收款人账户信息构造参与方。
     *
     * <p>实现要点：只有主体识别代码存在且不等于参与者代码时才按非直接业务主体填写；
     * 银行参与者保持非直接业务主体字段为空。
     *
     * @param channelCode 渠道代码。
     * @param participantCode 参与者代码。
     * @param identifier 主体识别代码。
     * @param socCode 统一社会信用代码。
     * @param accountName 账户名称。
     * @param accountNo 银行账号。
     * @param openBranchId 开户行系统行号。
     *
     * @return 参与方信息。
     */
    private HistoryPartyInfo paymentParty(
        String channelCode,
        String participantCode,
        String identifier,
        String socCode,
        String accountName,
        String accountNo,
        String openBranchId
    ) {
        HistoryPartyInfo info = party(channelCode, participantCode, identifier);
        if (info == null) {
            return null;
        }
        boolean nonDirect = !trim(identifier).isEmpty()
            && !trim(identifier).equals(trim(participantCode));
        if (nonDirect) {
            if (!trim(accountName).isEmpty()) {
                info.setNonDirectName(trim(accountName));
            }
            if (!trim(socCode).isEmpty()) {
                info.setNonDirectIdentifier(trim(socCode));
            }
            if (!trim(accountNo).isEmpty()) {
                info.setBankAccountNo(trim(accountNo));
                info.setDistType(DIST_TYPE_BANK);
            }
            if (!trim(openBranchId).isEmpty()) {
                info.setOpenBankParticipantCode(normalizeOpenBank(openBranchId));
            }
        }
        return info;
    }

    /**
     * 回退出票人和承兑人，用于出票、承兑等以出票人/承兑人为双方的业务。
     *
     * @param row 历史行为行数据。
     *
     * @return 申请人为出票人、应答人为承兑人的参与方组合。
     */
    private HistoryPartyPair fallbackBillParties(Map<String, Object> row) {
        return new HistoryPartyPair(
            party(value(row, "drawer_channel_code"),
                value(row, "drawer_participant_code"),
                value(row, "drawer_participant_identifier")),
            party(value(row, "acceptor_channel_code"),
                value(row, "acceptor_participant_code"),
                value(row, "acceptor_participant_identifier"))
        );
    }

    /**
     * 判断事件是否没有申请人和应答人语义。
     *
     * @param eventType 已转大写的事件类型。
     *
     * @return 到期、逾期、冻结等系统事件返回 true。
     */
    private boolean isSystemOnlyEvent(String eventType) {
        return eventType.contains("BILL_DUE")
            || eventType.contains("BILL_OVERDUE")
            || eventType.contains("BILL_FROZEN")
            || eventType.contains("BILL_FREEZE_RELEASED")
            || eventType.contains("CANCEL");
    }

    /**
     * 把 12 位开户行系统行号规范为 9 位参与者代码。
     *
     * @param openBankId 开户行系统行号或参与者代码。
     *
     * @return 9 位参与者代码；无法规范化时返回原值。
     */
    private String normalizeOpenBank(String openBankId) {
        String value = trim(openBankId);
        if (value.length() == 12 && value.startsWith("000")) {
            return value.substring(3);
        }
        if (value.length() > 9) {
            return value.substring(value.length() - 9);
        }
        return value;
    }

    /**
     * 读取映射中的字符串值并去空白。
     *
     * @param row 行数据。
     * @param name 列名。
     *
     * @return 字符串值；缺失时返回空串。
     */
    private String value(Map<String, Object> row, String name) {
        Object value = row.get(name);
        if (value == null) {
            value = row.get(name.toUpperCase());
        }
        return value == null ? "" : String.valueOf(value).trim();
    }

    /**
     * 读取映射中的长整数值。
     *
     * @param row 行数据。
     * @param name 列名。
     *
     * @return 长整数值；缺失时返回 null。
     */
    private Long asLong(Map<String, Object> row, String name) {
        Object value = row.get(name);
        if (value == null) {
            value = row.get(name.toUpperCase());
        }
        return value == null ? null : Long.valueOf(String.valueOf(value));
    }

    /**
     * 去除字符串首尾空白，空值转为空串。
     *
     * @param value 原始字符串。
     *
     * @return 规范化后的字符串。
     */
    private String trim(String value) {
        return value == null ? "" : value.trim();
    }

    /**
     * 返回第一个非空字符串。
     *
     * @param first 首选值。
     * @param second 备选值。
     *
     * @return 首选值非空时返回首选值，否则返回备选值。
     */
    private String firstNonBlank(String first, String second) {
        String left = trim(first);
        return left.isEmpty() ? trim(second) : left;
    }
}
