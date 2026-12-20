package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.Cim025Detail;
import com.finance.billsim.domain.Cim025History;
import com.finance.billsim.domain.HistoryPartyInfo;
import com.finance.billsim.domain.TradeContractRecord;
import com.finance.billsim.domain.TradeInfoRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.persistence.mapper.TradeInfoMapper;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 组装票据正背面标准票样展示数据。
 *
 * <p><b>职责契约：</b>只读聚合边界：本类复用 {@link Cim025Assembler}、业务主体主数据、
 * 贸易背景登记和当前票交所业务日期，为管理端“票面正背面”提供与票交所展示规范一致的只读快照；
 * 不修改票据状态、不产生报文或下行任务。
 * <p><b>结构说明：</b>入口为 {@link #loadSpecimen(Long)}，返回显示日期、票据主档、
 * 增强后的参与方明细、承兑状态与承兑日期、保证记录、背面历史行为链和贸易背景摘要。
 * <p><b>关键不变量：</b>显示日期必须来自 {@link BusinessDateProvider}；
 * 未完成承兑（状态为“已出票”）时 {@code accepted} 必须为 {@code false}，供前端严格隐藏承兑人信息。
 */
@Service
public class BillSpecimenService {
    private static final String BILL_STATUS_ISSUED = "已出票";
    private static final String ENDOR_ACCEPTANCE = "ET01";
    private static final String ENDOR_GUARANTEE = "ET02";
    private static final String ENDOR_ISSUE = "ET18";
    private static final String BEHAVIOR_ISSUE = "BB01";
    private static final String BEHAVIOR_ENDORSEMENT = "BB02";

    private final BusinessMapper businessMapper;
    private final BusinessSubjectMapper businessSubjectMapper;
    private final TradeInfoMapper tradeInfoMapper;
    private final Cim025Assembler cim025Assembler;
    private final BusinessDateProvider businessDateProvider;
    @Autowired(required = false)
    private BackEndorsementDetectionService backEndorsementDetectionService;

    /**
     * 构造票据票样组装服务。
     *
     * <p>实现要点：仅注入只读查询和快照组装依赖，构造阶段不访问数据库。
     *
     * @param businessMapper 票据主档查询接口。
     * @param businessSubjectMapper 机构参与者主数据查询接口。
     * @param tradeInfoMapper 贸易信息登记查询接口。
     * @param cim025Assembler CIM.025 参与方与历史行为组装器。
     * @param businessDateProvider 当前票交所业务日期提供器。
     */
    public BillSpecimenService(
        BusinessMapper businessMapper,
        BusinessSubjectMapper businessSubjectMapper,
        TradeInfoMapper tradeInfoMapper,
        Cim025Assembler cim025Assembler,
        BusinessDateProvider businessDateProvider
    ) {
        this.businessMapper = businessMapper;
        this.businessSubjectMapper = businessSubjectMapper;
        this.tradeInfoMapper = tradeInfoMapper;
        this.cim025Assembler = cim025Assembler;
        this.businessDateProvider = businessDateProvider;
    }

    /**
     * 按票据主键组装正背面标准票样展示快照。
     *
     * <p>实现要点：读取票据详情后，借助 {@link Cim025Assembler} 解析参与方企业账户、
     * 开户行及背面历史行为链，并补充机构主数据全称与有效贸易背景登记摘要。
     *
     * @param billId 票据数据库主键。
     *
     * @return 票样展示快照；票据不存在时返回 {@code null}。
     */
    public Map<String, Object> loadSpecimen(Long billId) {
        BillRecord bill = businessMapper.findBillDetailById(billId);
        if (bill == null) {
            return null;
        }
        Cim025Detail detail = cim025Assembler.assemble(bill);
        Map<String, BranchParticipantRecord> branchCache =
            new LinkedHashMap<String, BranchParticipantRecord>();

        boolean accepted = !BILL_STATUS_ISSUED.equals(bill.getBillStatus());
        LocalDate acceptDate = null;
        List<Map<String, Object>> guarantees = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> backHistory = new ArrayList<Map<String, Object>>();

        List<Cim025History> historyEntries =
            detail.getHistory() == null
                ? new ArrayList<Cim025History>()
                : detail.getHistory();
        BackEndorsementDetectionService.BackEndorsementReport backReport =
            backEndorsementDetectionService != null
                ? backEndorsementDetectionService.analyzeBill(bill)
                : BackEndorsementDetectionService.BackEndorsementReport.empty();

        for (Cim025History entry : historyEntries) {
            String endorType = entry.getEndorType();
            if (ENDOR_ACCEPTANCE.equals(endorType)) {
                if (acceptDate == null && entry.getDate() != null) {
                    acceptDate = entry.getDate();
                }
                continue;
            }
            if (ENDOR_ISSUE.equals(endorType)) {
                continue;
            }
            Map<String, Object> item = buildHistoryItem(entry, branchCache);
            if (("ET05".equals(endorType) || "ET03".equals(endorType)) && backReport.backEndorsed) {
                Map<String, Object> matchedHit = matchBackEndorsementHit(entry, backReport);
                if (matchedHit != null) {
                    item.put("backEndorsed", Boolean.TRUE);
                    item.put("backEndorseType", matchedHit.get("type"));
                    item.put("backEndorseLabel", matchedHit.get("typeLabel"));
                    item.put("backEndorseLegalHint", matchedHit.get("legalHint"));
                }
            }
            backHistory.add(item);
            if (ENDOR_GUARANTEE.equals(endorType)) {
                guarantees.add(item);
            }
        }

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        LocalDate displayDate = businessDateProvider.currentDate();
        result.put("displayDate", displayDate == null ? null : displayDate.toString());
        result.put("bill", bill);
        result.put("accepted", accepted);
        result.put("acceptDate", acceptDate == null ? null : acceptDate.toString());
        result.put(
            "drawer",
            buildPartyView(
                detail.getDrawer(),
                bill.getDrawerName(),
                bill.getDrawerParticipantCode(),
                bill.getDrawerParticipantIdentifier(),
                bill.getDrawerChannelCode(),
                branchCache
            )
        );
        result.put(
            "payee",
            buildPartyView(
                detail.getPayee(),
                bill.getPayeeName(),
                bill.getPayeeParticipantCode(),
                bill.getPayeeParticipantIdentifier(),
                bill.getPayeeChannelCode(),
                branchCache
            )
        );
        result.put(
            "acceptor",
            buildPartyView(
                detail.getAcceptor(),
                bill.getAcceptorName(),
                bill.getAcceptorParticipantCode(),
                bill.getAcceptorParticipantIdentifier(),
                bill.getAcceptorChannelCode(),
                branchCache
            )
        );
        result.put(
            "holder",
            buildPartyView(
                detail.getHolder(),
                bill.getCurrentHolderName(),
                bill.getCurrentHolderParticipantCode(),
                bill.getCurrentHolderParticipantIdentifier(),
                bill.getCurrentHolderChannelCode(),
                branchCache
            )
        );
        result.put(
            "releaseBank",
            buildPartyView(detail.getReleaseBank(), null, null, null, null, branchCache)
        );
        result.put(
            "discountBank",
            buildPartyView(detail.getDiscountBank(), null, null, null, null, branchCache)
        );
        result.put("guarantees", guarantees);
        result.put("history", backHistory);
        result.put("tradeInfo", buildTradeInfoSummary(bill.getPackageNo()));
        result.put("backEndorsement", backReport.toMap());
        return result;
    }

    private Map<String, Object> matchBackEndorsementHit(
        Cim025History entry,
        BackEndorsementDetectionService.BackEndorsementReport report
    ) {
        String appCode = resolvePartyCode(entry.getApplicant());
        String respCode = resolvePartyCode(entry.getRespondent());
        if (appCode != null && !appCode.isEmpty() && respCode != null && !respCode.isEmpty()) {
            for (Map<String, Object> hit : report.hits) {
                if (appCode.equals(String.valueOf(hit.get("endorserKey")))
                    && respCode.equals(String.valueOf(hit.get("endorseeKey")))) {
                    return hit;
                }
            }
        }
        String seq = entry.getBillBehaviorSeq() == null ? null : entry.getBillBehaviorSeq().trim();
        for (Map<String, Object> hit : report.hits) {
            Object hitSeq = hit.get("behaviorSeq");
            if (seq != null && !seq.isEmpty() && hitSeq != null && seq.equals(String.valueOf(hitSeq).trim())) {
                return hit;
            }
        }
        if (respCode != null && !respCode.isEmpty()) {
            for (Map<String, Object> hit : report.hits) {
                if (respCode.equals(String.valueOf(hit.get("endorseeKey")))) {
                    return hit;
                }
            }
        }
        return null;
    }

    /**
     * 组装单条背面历史行为条目，补齐申请方与应答方的可读名称。
     *
     * @param entry CIM.025 历史行为条目。
     * @param branchCache 机构参与者查询缓存。
     *
     * @return 前端背面列表可直接展示的键值映射。
     */
    private Map<String, Object> buildHistoryItem(
        Cim025History entry,
        Map<String, BranchParticipantRecord> branchCache
    ) {
        Map<String, Object> item = new LinkedHashMap<String, Object>();
        item.put("endorType", entry.getEndorType());
        item.put("date", entry.getDate() == null ? null : entry.getDate().toString());
        item.put("signUpMark", entry.getSignUpMark());
        item.put("signUpCode", entry.getSignUpCode());
        item.put("settlementResult", entry.getSettlementResult());
        item.put("billBehaviorSeq", entry.getBillBehaviorSeq());
        item.put("applicantName", resolvePartyLabel(entry.getApplicant(), branchCache));
        item.put("applicantCode", resolvePartyCode(entry.getApplicant()));
        item.put("respondentName", resolvePartyLabel(entry.getRespondent(), branchCache));
        item.put("respondentCode", resolvePartyCode(entry.getRespondent()));
        return item;
    }

    /**
     * 组装票面参与方信息（全称、账号/票据账号、统一社会信用代码、开户行及机构类型）。
     *
     * @param partyInfo 历史参与方解析结果，可为空。
     * @param fallbackName 票据主档带出的名称。
     * @param fallbackParticipantCode 票据主档参与者代码。
     * @param fallbackIdentifier 票据主档主体识别代码。
     * @param fallbackChannelCode 票据主档渠道代码。
     * @param branchCache 机构参与者查询缓存。
     *
     * @return 参与方展示对象；全部字段为空时返回 {@code null}。
     */
    private Map<String, Object> buildPartyView(
        HistoryPartyInfo partyInfo,
        String fallbackName,
        String fallbackParticipantCode,
        String fallbackIdentifier,
        String fallbackChannelCode,
        Map<String, BranchParticipantRecord> branchCache
    ) {
        String participantCode = firstNonBlank(
            partyInfo == null ? null : partyInfo.getParticipantCode(),
            fallbackParticipantCode
        );
        String identifier = firstNonBlank(
            partyInfo == null ? null : partyInfo.getIdentifier(),
            fallbackIdentifier
        );
        String channelCode = firstNonBlank(
            partyInfo == null ? null : partyInfo.getChannelCode(),
            fallbackChannelCode
        );
        boolean nonDirect = partyInfo != null && partyInfo.hasNonDirectInfo();
        BranchParticipantRecord participantBranch = findBranch(participantCode, branchCache);

        String openBankCode = firstNonBlank(
            partyInfo == null ? null : partyInfo.getOpenBankParticipantCode(),
            participantCode
        );
        BranchParticipantRecord openBankBranch = findBranch(openBankCode, branchCache);

        String name;
        if (nonDirect) {
            name = firstNonBlank(
                partyInfo.getNonDirectName(),
                partyInfo.getBankAccountName(),
                fallbackName,
                identifier
            );
        } else {
            name = firstNonBlank(
                fallbackName,
                participantBranch == null ? null : participantBranch.getFullNameZh(),
                participantBranch == null ? null : participantBranch.getShortNameZh(),
                participantCode,
                identifier
            );
        }

        String accountNo = firstNonBlank(
            partyInfo == null ? null : partyInfo.getBankAccountNo(),
            partyInfo == null ? null : partyInfo.getTicketAccountNo(),
            !nonDirect && participantBranch != null ? participantBranch.getBranchAccountId() : null,
            identifier
        );
        String creditCode = firstNonBlank(
            partyInfo == null ? null : partyInfo.getNonDirectIdentifier(),
            !nonDirect && participantBranch != null ? participantBranch.getSocCode() : null
        );
        String openBankName = firstNonBlank(
            openBankBranch == null ? null : openBankBranch.getFullNameZh(),
            openBankBranch == null ? null : openBankBranch.getShortNameZh(),
            !nonDirect ? name : null
        );
        String openBankDisplayCode = firstNonBlank(
            openBankBranch == null ? null : openBankBranch.getSystemBankCode(),
            openBankCode
        );

        if (
            blank(name)
                && blank(accountNo)
                && blank(participantCode)
                && blank(identifier)
        ) {
            return null;
        }

        Map<String, Object> view = new LinkedHashMap<String, Object>();
        view.put("name", name);
        view.put("accountNo", accountNo);
        view.put("ticketAccountNo", partyInfo == null ? null : emptyToNull(partyInfo.getTicketAccountNo()));
        view.put("creditCode", creditCode);
        view.put("openBankName", openBankName);
        view.put("openBankCode", openBankDisplayCode);
        view.put("participantCode", participantCode);
        view.put("channelCode", channelCode);
        view.put("directParticipant", !nonDirect);
        view.put("branchClass", participantBranch == null ? null : participantBranch.getBranchClass());
        view.put("branchType", participantBranch == null ? null : participantBranch.getBranchType());
        view.put("address", participantBranch == null ? null : participantBranch.getAddress());
        return view;
    }

    /**
     * 汇总票据对应的有效 CIM.031 贸易信息登记计数和首份合同号。
     *
     * @param packageNo 票据包号。
     *
     * @return 贸易背景摘要映射。
     */
    private Map<String, Object> buildTradeInfoSummary(String packageNo) {
        Map<String, Object> summary = new LinkedHashMap<String, Object>();
        if (blank(packageNo)) {
            summary.put("activeCount", 0);
            summary.put("issueCount", 0);
            summary.put("endorsementCount", 0);
            summary.put("contractNo", null);
            return summary;
        }
        int issueCount = tradeInfoMapper.countActiveByPackageAndBehavior(
            packageNo,
            BEHAVIOR_ISSUE
        );
        int endorsementCount = tradeInfoMapper.countActiveByPackageAndBehavior(
            packageNo,
            BEHAVIOR_ENDORSEMENT
        );
        String contractNo = null;
        TradeInfoRecord issueTrade = tradeInfoMapper.findFirstActiveByPackageAndBehavior(
            packageNo,
            BEHAVIOR_ISSUE
        );
        if (issueTrade != null && issueTrade.getId() != null) {
            List<TradeContractRecord> contracts = tradeInfoMapper.findContracts(issueTrade.getId());
            if (contracts != null && !contracts.isEmpty()) {
                contractNo = emptyToNull(contracts.get(0).getContNo());
            }
        }
        summary.put("activeCount", issueCount + endorsementCount);
        summary.put("issueCount", issueCount);
        summary.put("endorsementCount", endorsementCount);
        summary.put("contractNo", contractNo);
        return summary;
    }

    /**
     * 解析历史行为参与方的展示名称，企业主体优先取企业全称，直接参与者优先取机构全称。
     *
     * @param info 参与方信息。
     * @param branchCache 机构查询缓存。
     *
     * @return 可读名称；参与方为空时返回 {@code null}。
     */
    private String resolvePartyLabel(
        HistoryPartyInfo info,
        Map<String, BranchParticipantRecord> branchCache
    ) {
        if (info == null) {
            return null;
        }
        if (info.hasNonDirectInfo()) {
            return firstNonBlank(
                info.getNonDirectName(),
                info.getBankAccountName(),
                info.getIdentifier(),
                info.getParticipantCode()
            );
        }
        BranchParticipantRecord branch = findBranch(info.getParticipantCode(), branchCache);
        return firstNonBlank(
            branch == null ? null : branch.getFullNameZh(),
            branch == null ? null : branch.getShortNameZh(),
            info.getParticipantCode(),
            info.getIdentifier()
        );
    }

    /**
     * 提取历史行为参与方用于副行展示的代码。
     *
     * @param info 参与方信息。
     *
     * @return 识别代码或参与者代码；为空时返回 {@code null}。
     */
    private String resolvePartyCode(HistoryPartyInfo info) {
        if (info == null) {
            return null;
        }
        return firstNonBlank(info.getIdentifier(), info.getParticipantCode(), info.getChannelCode());
    }

    /**
     * 按参与者代码查询机构参与者主数据并缓存单次请求内的查询结果。
     *
     * @param participantCode 9 位参与者代码。
     * @param cache 请求内缓存。
     *
     * @return 机构参与者记录；代码为空或未命中时返回 {@code null}。
     */
    private BranchParticipantRecord findBranch(
        String participantCode,
        Map<String, BranchParticipantRecord> cache
    ) {
        if (blank(participantCode)) {
            return null;
        }
        String key = participantCode.trim();
        if (cache.containsKey(key)) {
            return cache.get(key);
        }
        BranchParticipantRecord record =
            businessSubjectMapper.findBranchByParticipantCode(key);
        cache.put(key, record);
        return record;
    }

    /**
     * 返回第一个非空字符串，否则返回 {@code null}。
     *
     * @param values 候选字符串数组。
     *
     * @return 第一个去除首尾空白后非空的值；全部为空时返回 {@code null}。
     */
    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (!blank(value)) {
                return value.trim();
            }
        }
        return null;
    }

    /**
     * 将空字符串或纯空白字符串规范为 {@code null}。
     *
     * @param value 原始字符串。
     *
     * @return 去除首尾空白后的字符串或 {@code null}。
     */
    private String emptyToNull(String value) {
        return blank(value) ? null : value.trim();
    }

    /**
     * 判断字符串是否为空或全空白。
     *
     * @param value 待判断字符串。
     *
     * @return 空或全空白返回 {@code true}。
     */
    private boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
