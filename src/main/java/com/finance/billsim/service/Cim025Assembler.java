package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.Cim025Detail;
import com.finance.billsim.domain.Cim025History;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.HistoryPartyInfo;
import com.finance.billsim.domain.HistoryPartyPair;
import com.finance.billsim.domain.RecourseRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.DiscountMapper;
import com.finance.billsim.persistence.mapper.RecourseMapper;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * 组装 CIM.025.001 的参与方、历史行为和扩展信息。
 *
 * <p><b>职责契约：</b>业务边界：本类只读取票据主档、状态事件、贴现和追索记录，把原始
 * 业务数据转换为 CIM.025 所需的展示快照；不生成报文、不修改票据状态。
 * <p><b>结构说明：</b>主要入口为 `assemble`；内部按票据当事人、解付行、贴现机构、
 * 历史行为和追索权范围分区组装。
 * <p><b>关键不变量：</b>历史行为按发生时间升序且同一业务案例同一行为只保留最终结果；
 * 无法解析申请人的历史行为不得下发，不得回退到无关角色。
 */
@Service
public class Cim025Assembler {
    private final MaturityHistoryPartyResolver partyResolver;
    private final BusinessMapper businessMapper;
    private final DiscountMapper discountMapper;
    private final RecourseMapper recourseMapper;

    /**
     * 构造 CIM.025 组装器。
     *
     * @param partyResolver 历史行为当事人解析器。
     * @param businessMapper 票据和历史事件查询接口。
     * @param discountMapper 贴现记录查询接口。
     * @param recourseMapper 追索记录查询接口。
     */
    public Cim025Assembler(
        MaturityHistoryPartyResolver partyResolver,
        BusinessMapper businessMapper,
        DiscountMapper discountMapper,
        RecourseMapper recourseMapper
    ) {
        this.partyResolver = partyResolver;
        this.businessMapper = businessMapper;
        this.discountMapper = discountMapper;
        this.recourseMapper = recourseMapper;
    }

    /**
     * 为一张票据组装 CIM.025 详情快照。
     *
     * <p>实现要点：参与方按票据主档渠道、参与者代码和主体识别代码解析；历史行为读取
     * 状态事件并按事件类型映射 EndorTp；贴现机构只在存在已生效贴现关系时下发。
     *
     * @param bill 票据主档。
     *
     * @return 已组装的 CIM.025 详情；票据为空时返回空详情。
     */
    public Cim025Detail assemble(BillRecord bill) {
        Cim025Detail detail = new Cim025Detail();
        if (bill == null) {
            return detail;
        }
        detail.setDrawer(party(
            bill.getDrawerChannelCode(),
            bill.getDrawerParticipantCode(),
            bill.getDrawerParticipantIdentifier()
        ));
        detail.setAcceptor(party(
            bill.getAcceptorChannelCode(),
            bill.getAcceptorParticipantCode(),
            bill.getAcceptorParticipantIdentifier()
        ));
        detail.setPayee(party(
            bill.getPayeeChannelCode(),
            bill.getPayeeParticipantCode(),
            bill.getPayeeParticipantIdentifier()
        ));
        detail.setHolder(party(
            bill.getCurrentHolderChannelCode(),
            bill.getCurrentHolderParticipantCode(),
            bill.getCurrentHolderParticipantIdentifier()
        ));
        detail.setReleaseBank(releaseBank(detail.getAcceptor()));
        detail.setDiscountBank(discountBank(bill));
        detail.setRecourseScope(bill.getRecourseScope());
        detail.setHistory(history(bill, detail.getDrawer()));
        return detail;
    }

    /**
     * 解析票据当事人，保留直接/非直接主体信息。
     *
     * @param channelCode 业务办理渠道代码。
     * @param participantCode 参与者代码。
     * @param identifier 主体识别代码或票据账户号。
     *
     * @return 参与方信息；全部为空时返回 null。
     */
    private HistoryPartyInfo party(
        String channelCode,
        String participantCode,
        String identifier
    ) {
        return partyResolver.party(channelCode, participantCode, identifier);
    }

    /**
     * 按电票解付行口径解析承兑人开户行。
     *
     * <p>实现要点：承兑人为企业且能解析开户行时，使用开户行参与者；否则银票承兑人
     * 自身就是解付行。无法解析时返回 null，由 writer 省略该块。
     *
     * @param acceptor 承兑人参与方。
     *
     * @return 解付行参与方；无法解析时返回 null。
     */
    private HistoryPartyInfo releaseBank(HistoryPartyInfo acceptor) {
        if (acceptor == null) {
            return null;
        }
        if (acceptor.hasNonDirectInfo()
            && !blank(acceptor.getOpenBankParticipantCode())) {
            HistoryPartyInfo openBank = partyResolver.party(
                null,
                acceptor.getOpenBankParticipantCode(),
                null
            );
            if (openBank != null) {
                return openBank;
            }
        }
        return acceptor;
    }

    /**
     * 解析最近一笔已生效贴现的贴现行/投资者。
     *
     * @param bill 票据主档。
     *
     * @return 贴现机构参与方；尚未贴现时返回 null。
     */
    private HistoryPartyInfo discountBank(BillRecord bill) {
        if (bill.getId() == null) {
            return null;
        }
        DiscountRecord discount =
            discountMapper.findLatestCompletedDiscountByBillId(bill.getId());
        if (discount == null) {
            return null;
        }
        return party(
            discount.getInvestorChannelCode(),
            discount.getInvestorParticipantCode(),
            discount.getInvestorParticipantIdentifier()
        );
    }

    /**
     * 组装票据历史行为列表。
     *
     * <p>实现要点：沿 `parentBillId` 向上追溯当前子票拆包前的祖先票据历史，排除祖先在
     * 拆包之后发生的剩余包事件；同一业务案例同一行为只保留最后一条结果，并按事件时间升序输出。
     *
     * @param bill 票据主档。
     * @param drawer 已解析的出票人，供出票行为作为申请人。
     *
     * @return 按发生时间升序的历史行为列表；无历史时返回空列表。
     */
    private List<Cim025History> history(BillRecord bill, HistoryPartyInfo drawer) {
        if (bill.getId() == null) {
            return Collections.emptyList();
        }
        List<Map<String, Object>> rows = collectHistoryRows(bill);
        if (rows.isEmpty()) {
            return Collections.emptyList();
        }
        Map<String, Map<String, Object>> selected =
            new LinkedHashMap<String, Map<String, Object>>();
        for (Map<String, Object> row : rows) {
            String eventType = value(row, "event_type").toUpperCase();
            Long caseId = asLong(row, "business_case_id");
            String endorType = endorType(eventType, caseId);
            if (endorType == null || !isHistoryEvent(eventType)) {
                continue;
            }
            Long eventId = asLong(row, "event_id");
            String key = (caseId == null ? "E" + eventId : "C" + caseId)
                + "|" + endorType;
            // 同一业务案例先 APPLIED 后 ACCEPTED 时保留最后一条结果。
            selected.put(key, row);
        }
        List<Map<String, Object>> ordered =
            new ArrayList<Map<String, Object>>(selected.values());
        Collections.sort(ordered, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> left, Map<String, Object> right) {
                LocalDateTime leftTime = asDateTime(left, "event_time");
                LocalDateTime rightTime = asDateTime(right, "event_time");
                int compared = leftTime.compareTo(rightTime);
                if (compared != 0) {
                    return compared;
                }
                return Long.compare(
                    asLong(left, "event_id"),
                    asLong(right, "event_id")
                );
            }
        });
        List<Cim025History> history = new ArrayList<Cim025History>();
        for (Map<String, Object> row : ordered) {
            String eventType = value(row, "event_type").toUpperCase();
            String endorType = endorType(eventType, asLong(row, "business_case_id"));
            HistoryPartyInfo applicant;
            HistoryPartyInfo respondent;
            if (eventType.contains("ISSUE")) {
                applicant = drawer;
                respondent = null;
            } else if (eventType.contains("RECOURSE")) {
                HistoryPartyPair pair = recourseParties(row);
                applicant = pair.getApplicant();
                respondent = pair.getRespondent();
            } else {
                HistoryPartyPair pair = partyResolver.resolve(row);
                applicant = pair.getApplicant();
                respondent = pair.getRespondent();
            }
            if (applicant == null || blank(applicant.getChannelCode())) {
                continue;
            }
            Cim025History entry = new Cim025History();
            entry.setApplicant(applicant);
            entry.setRespondent(respondent);
            entry.setEndorType(endorType);
            entry.setDate(resolveHistoryDate(row, eventType));
            entry.setSignUpMark(signUpMark(eventType));
            entry.setSettlementResult(settlementResult(eventType));
            entry.setBillBehaviorSeq(String.format(
                "%05d",
                asLong(row, "event_id") % 100000L
            ));
            history.add(entry);
        }
        return history;
    }

    /**
     * 收集当前票据及多级拆包祖先在拆包边界之前的全部状态事件行。
     *
     * <p>实现要点：从当前票据向上遍历 `parentBillId`（上限 64 层且防环），每一层祖先仅纳入
     * 拆包业务案例号之前且不晚于子票创建时间的事件，避免剩余父包后续背书/质押/风控事件污染已拆出子票。
     *
     * @param bill 当前票据主档。
     *
     * @return 合并后的状态事件行列表；无记录时返回空列表。
     */
    private List<Map<String, Object>> collectHistoryRows(BillRecord bill) {
        List<Map<String, Object>> collected = new ArrayList<Map<String, Object>>();
        Set<Long> visited = new HashSet<Long>();
        BillRecord current = bill;
        Long maxCaseIdExclusive = null;
        LocalDateTime maxEventTimeInclusive = null;
        while (current != null
            && current.getId() != null
            && visited.add(current.getId())
            && visited.size() <= 64) {
            List<Map<String, Object>> rows =
                businessMapper.findBillHistoryRows(current.getId());
            if (rows != null && !rows.isEmpty()) {
                for (Map<String, Object> row : rows) {
                    if (isAfterSplitBoundary(row, maxCaseIdExclusive, maxEventTimeInclusive)) {
                        continue;
                    }
                    collected.add(row);
                }
            }
            if (current.getParentBillId() == null) {
                break;
            }
            Long splitCaseId = current.getSplitBusinessCaseId();
            if (splitCaseId != null) {
                maxCaseIdExclusive = maxCaseIdExclusive == null
                    ? splitCaseId
                    : Math.min(maxCaseIdExclusive, splitCaseId);
            }
            LocalDateTime splitCreatedAt = current.getCreatedAt();
            if (splitCreatedAt != null) {
                maxEventTimeInclusive = (maxEventTimeInclusive == null
                    || splitCreatedAt.isBefore(maxEventTimeInclusive))
                    ? splitCreatedAt
                    : maxEventTimeInclusive;
            }
            current = businessMapper.findBillById(current.getParentBillId());
        }
        return collected;
    }

    /**
     * 判断祖先票据上的事件是否发生在子票拆出之后。
     *
     * <p>实现要点：按拆包业务案例号严格小于约束排除拆包及之后的业务案例事件；对无业务案例号的
     * 风险/场务事件，通过子票创建时间上限过滤拆包之后写入的剩余包事件。
     *
     * @param row 祖先票据状态事件行。
     * @param maxCaseIdExclusive 拆包业务案例号上界（不含），当前票据自身为 null。
     * @param maxEventTimeInclusive 子票创建时间上界（含），当前票据自身或内存新建时为 null。
     *
     * @return 若事件晚于拆包边界应被排除则返回 true。
     */
    private boolean isAfterSplitBoundary(
        Map<String, Object> row,
        Long maxCaseIdExclusive,
        LocalDateTime maxEventTimeInclusive
    ) {
        if (maxCaseIdExclusive != null) {
            Long rowCaseId = asLong(row, "business_case_id");
            if (rowCaseId != null && rowCaseId >= maxCaseIdExclusive) {
                return true;
            }
        }
        if (maxEventTimeInclusive != null) {
            LocalDateTime eventTime = asDateTime(row, "event_time");
            if (eventTime != null && eventTime.isAfter(maxEventTimeInclusive)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 解析历史行为应下发的 CPES 营业日期。
     *
     * <p>实现要点：出票事件优先取票据主档 `issue_date`；其余事件优先从 33 位触发报文标识号
     * 第 16–23 位（`yyyyMMdd`）提取 CPES 营业日期，避免营业日与物理自然日不一致时出现
     * `HistoryInf.Dt < IssDt` 倒挂；无规范报文标识号时回退 `event_time` 日期。
     *
     * @param row 历史事件行。
     * @param eventType 已转大写的事件类型。
     *
     * @return 历史行为日期；均无法解析时返回 null。
     */
    private LocalDate resolveHistoryDate(Map<String, Object> row, String eventType) {
        if (eventType.contains("ISSUE")) {
            LocalDate issueDate = asDate(row, "issue_date");
            if (issueDate != null) {
                return issueDate;
            }
        }
        LocalDate messageBusinessDate =
            parseBusinessDateFromMessageId(value(row, "trigger_message_id"));
        if (messageBusinessDate != null) {
            return messageBusinessDate;
        }
        LocalDate eventDate = asDate(row, "event_time");
        return eventDate != null ? eventDate : asDate(row, "issue_date");
    }

    /**
     * 从 33 位标准 CPES 报文标识号中提取第 16–23 位营业日期。
     *
     * <p>实现要点：仅当标识号长度为 33 位且第 16–23 位全为数字时按 `BASIC_ISO_DATE` 解析；
     * 非标准测试编号或解析失败时返回 null，交由上层安全回退。
     *
     * @param messageId 触发报文标识号。
     *
     * @return 解析出的营业日期；不符合标准格式时返回 null。
     */
    private LocalDate parseBusinessDateFromMessageId(String messageId) {
        if (blank(messageId) || messageId.length() != 33) {
            return null;
        }
        String datePart = messageId.substring(15, 23);
        for (int index = 0; index < datePart.length(); index++) {
            char ch = datePart.charAt(index);
            if (ch < '0' || ch > '9') {
                return null;
            }
        }
        try {
            return LocalDate.parse(datePart, DateTimeFormatter.BASIC_ISO_DATE);
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    /**
     * 解析追索行为的申请人和被追索人。
     *
     * @param row 历史事件行。
     *
     * @return 申请人和应答人；无法解析时回退到通用解析器。
     */
    private HistoryPartyPair recourseParties(Map<String, Object> row) {
        Long triggerId = asLong(row, "trigger_message_instance_id");
        if (triggerId != null) {
            RecourseRecord recourse =
                recourseMapper.findRecourseByApplicationMessageInstanceId(triggerId);
            if (recourse != null) {
                return new HistoryPartyPair(
                    party(
                        recourse.getRecourserChannelCode(),
                        recourse.getRecourserParticipantCode(),
                        recourse.getRecourserIdentifier()
                    ),
                    party(
                        recourse.getRecourseeChannelCode(),
                        recourse.getRecourseeParticipantCode(),
                        recourse.getRecourseeIdentifier()
                    )
                );
            }
        }
        return partyResolver.resolve(row);
    }

    /**
     * 判断事件是否属于应下发的已完成历史行为。
     *
     * <p>实现要点：过滤申请中、已撤销、系统到期/逾期和纯场务事件；其余事件必须能映射
     * 到 EndorTp 才进入历史链。
     *
     * @param eventType 已转大写的事件类型。
     *
     * @return 需要下发时返回 true。
     */
    private boolean isHistoryEvent(String eventType) {
        if (eventType.endsWith("_APPLIED")
            || eventType.endsWith("_INITIATED")
            || eventType.endsWith("_PENDING")
            || eventType.endsWith("_CANCELED")
            || eventType.endsWith("_VOIDED")
            || eventType.endsWith("_REMOVED")
            || eventType.endsWith("_EXPIRED")
            || eventType.endsWith("_TERMINATED")
            || eventType.endsWith("_FAILED")
            || eventType.contains("FORWARDED_EXTERNAL")
            || eventType.contains("PARTIAL_SPLIT")
            || eventType.contains("BILL_DUE")
            || eventType.contains("BILL_OVERDUE")
            || eventType.contains("ADMIN_BILL_STATE")
            || eventType.contains("BILL_WITHDRAWN")
            || eventType.contains("TRANSFERABILITY_REVOKED")
            || eventType.contains("SUPERSEDED")
            || eventType.contains("PENDING_BUSINESS_EXPIRED")
            || eventType.contains("OVERDUE")) {
            return false;
        }
        return endorType(eventType, null) != null;
    }

    /**
     * 把状态事件类型映射为票交所历史行为种类 EndorTp。
     *
     * @param eventType 已转大写的事件类型。
     * @param businessCaseId 关联业务案例 ID，用于区分买断式与回购式贴现。
     *
     * @return EndorTp 代码；无法映射时返回 null。
     */
    private String endorType(String eventType, Long businessCaseId) {
        if ("REDISCOUNT_PLEDGE_MATURED".equals(eventType)) {
            return "ET22";
        }
        if ("REDISCOUNT_PLEDGE_DEAL".equals(eventType)) {
            return "ET21";
        }
        if ("REDISCOUNT_BUYOUT_DEAL".equals(eventType)) {
            return "ET05";
        }
        if ("TRADE_REPO_PLEDGE_MATURED".equals(eventType)) {
            return "ET20";
        }
        if ("TRADE_REPO_PLEDGE_ACCEPTED".equals(eventType)
            || "TRADE_ANONYMOUS_CLEARING_SUCCEEDED".equals(eventType)
            || "TRADE_ANONYMOUS_PLEDGED".equals(eventType)) {
            return "ET19";
        }
        if ("TRADE_REPO_BUYOUT_MATURED".equals(eventType)) {
            return "ET17";
        }
        if ("TRADE_REPO_BUYOUT_ACCEPTED".equals(eventType)) {
            return "ET13";
        }
        if ("TRADE_QUOTE_ACCEPTED".equals(eventType)
            || "TRADE_CLICK_ACCEPTED".equals(eventType)) {
            return "ET05";
        }
        if (eventType.startsWith("REDISCOUNT_") || eventType.startsWith("TRADE_")) {
            return null;
        }
        if (eventType.contains("REPO_REDEMPTION")) {
            return "ET15";
        }
        if (eventType.contains("PLEDGE_RELEASE")) {
            return "ET04";
        }
        if (eventType.contains("PLEDGE")) {
            return "ET03";
        }
        if (eventType.contains("GUARANTEE")) {
            return "ET02";
        }
        if (eventType.contains("ENDORSEMENT")) {
            return "ET05";
        }
        if (eventType.contains("DISCOUNT_REDEMPTION")) {
            return "ET15";
        }
        if (eventType.contains("DISCOUNT")) {
            if (businessCaseId != null) {
                DiscountRecord discount =
                    discountMapper.findDiscountByBusinessCaseId(businessCaseId);
                if (discount != null && "BC08".equals(discount.getBusinessCategory())) {
                    return "ET05";
                }
            }
            return "ET14";
        }
        if (eventType.contains("FREEZE_RELEASE")
            || eventType.contains("RELEASE_FREEZE")) {
            return "ET07";
        }
        if (eventType.contains("FREEZE")) {
            return "ET06";
        }
        if (eventType.contains("CREDIT_ENHANCE")) {
            return "ET08";
        }
        if (eventType.contains("PAYMENT") || eventType.contains("PROMPT")) {
            return "ET09";
        }
        if (eventType.contains("RECOURSE")) {
            return "ET10";
        }
        if (eventType.contains("COLLECTION")) {
            return "ET18";
        }
        if (eventType.contains("ACCEPTANCE") || eventType.contains("ACCEPT")) {
            return "ET01";
        }
        if (eventType.contains("ISSUE")) {
            return "ET18";
        }
        return null;
    }

    /**
     * 由事件结果推导应答标识。
     *
     * @param eventType 已转大写的事件类型。
     *
     * @return SU01 表示拒绝/失败，SU00 表示同意/成功。
     */
    private String signUpMark(String eventType) {
        if (eventType.contains("REJECT")
            || eventType.contains("REFUS")
            || eventType.contains("FAIL")) {
            return "SU01";
        }
        return "SU00";
    }

    /**
     * 由提示付款事件推导结算结果。
     *
     * @param eventType 已转大写的事件类型。
     *
     * @return R20/R21；非提示付款结果返回 null。
     */
    private String settlementResult(String eventType) {
        if (!eventType.contains("PAYMENT") && !eventType.contains("PROMPT")) {
            return null;
        }
        if (eventType.contains("CLEARING_SUCCEEDED")
            || eventType.contains("PAYMENT_COMPLETED")
            || eventType.contains("PAYMENT_SETTLED")) {
            return "R20";
        }
        if (eventType.contains("CLEARING_FAILED")) {
            return "R21";
        }
        return null;
    }

    /**
     * 读取映射中的字符串值并去空白。
     *
     * @param row 行数据。
     * @param name 列名。
     *
     * @return 字符串值，空值为空串。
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
     * @return 长整数值；空值或无法解析时返回 null。
     */
    private Long asLong(Map<String, Object> row, String name) {
        Object value = row.get(name);
        if (value == null) {
            value = row.get(name.toUpperCase());
        }
        if (value == null) {
            return null;
        }
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : Long.valueOf(text);
    }

    /**
     * 读取映射中的时间值。
     *
     * @param row 行数据。
     * @param name 列名。
     *
     * @return 时间值；无法解析时返回 null。
     */
    private LocalDateTime asDateTime(Map<String, Object> row, String name) {
        Object value = row.get(name);
        if (value == null) {
            value = row.get(name.toUpperCase());
        }
        if (value instanceof Timestamp) {
            return ((Timestamp) value).toLocalDateTime();
        }
        if (value instanceof LocalDateTime) {
            return (LocalDateTime) value;
        }
        if (value instanceof java.util.Date) {
            return new Timestamp(((java.util.Date) value).getTime()).toLocalDateTime();
        }
        if (value instanceof LocalDate) {
            return ((LocalDate) value).atStartOfDay();
        }
        String text = value == null ? "" : String.valueOf(value).trim();
        if (text.isEmpty()) {
            return null;
        }
        return LocalDateTime.parse(text.replace(' ', 'T'));
    }

    /**
     * 读取映射中的日期值。
     *
     * @param row 行数据。
     * @param name 列名。
     *
     * @return 日期值；无法解析时返回 null。
     */
    private LocalDate asDate(Map<String, Object> row, String name) {
        LocalDateTime dateTime = asDateTime(row, name);
        return dateTime == null ? null : dateTime.toLocalDate();
    }

    /**
     * 判断字符串是否为空。
     *
     * @param value 待判断值。
     *
     * @return 空值或全空白时返回 true。
     */
    private boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
