package com.finance.billsim.service;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.EndorsementRecord;
import com.finance.billsim.domain.GuaranteeRecord;
import com.finance.billsim.domain.PaymentRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.domain.RecourseCandidate;
import com.finance.billsim.domain.RecourseRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.GraphTraceMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * 追索权连带责任地图只读聚合服务。
 *
 * <p><b>职责契约：</b>纯只读领域分析服务，不修改票据、追索或业务案例状态；综合现有追索责任顺位规则、
 * 全包父代血缘继承、回头票《票据法》第 69 条约束、有限追索（OP01）规则及已发生的追索清偿历史，
 * 为单张票据输出实战追索或拒付预演双模式责任盾牌图谱。
 * <p><b>结构说明：</b>核心协作者包括 {@code businessMapper}、{@code graphTraceMapper}、
 * {@code responsibilityService}、{@code backEndorsementDetectionService} 与 {@code businessDateProvider}；
 * 主入口为 {@link #buildForBill(Long)}，返回包含 {@code summary}、{@code backEndorsement}、
 * {@code recourser}、{@code shields} 与 {@code recourseHistory} 的只读视图。
 * <p><b>关键不变量：</b>绿盾（{@code ELIGIBLE}）集合严格受 {@link RecourseResponsibilityService}
 * 与《票据法》第 69 条约束收敛，不得越权将持票人自身、质权人、同债务人共同保证人、OP01 非承兑方或回头闭环受限方标为可直接追索；
 * 无合法被追索人时不抛出 HTTP 500，而是以空绿盾集和清晰受限原因返回。
 */
@Service
public class RecourseLiabilityMapService {

    private static final String MODE_ELIGIBLE = "ELIGIBLE_RECOURSE";
    private static final String MODE_PREVIEW = "PREVIEW_SIMULATION";
    private static final String MODE_CLOSED = "CLOSED_VIEW";
    private static final String MODE_BLOCKED = "BLOCKED_RISK";

    private static final String SHIELD_ELIGIBLE = "ELIGIBLE";
    private static final String SHIELD_IN_PROGRESS = "IN_PROGRESS";
    private static final String SHIELD_SETTLED = "SETTLED";
    private static final String SHIELD_RESTRICTED = "RESTRICTED";

    private static final Set<String> ACTIVE_RECOURSE_STATUSES = new HashSet<String>(
        Arrays.asList("NOTIFIED", "PENDING", "WAIT_SETTLEMENT", "SETTLEMENT_PENDING")
    );
    private static final Set<String> SETTLED_RECOURSE_STATUSES = new HashSet<String>(
        Arrays.asList("SETTLED", "COMPLETED", "PARTIALLY_SETTLED")
    );
    private static final Set<String> VALID_DISCOUNT_STATUSES = new HashSet<String>(
        Arrays.asList("ACTIVE", "REDEEMED", "OVERDUE")
    );

    private final BusinessMapper businessMapper;
    private final GraphTraceMapper graphTraceMapper;
    private final RecourseResponsibilityService responsibilityService;
    private final BackEndorsementDetectionService backEndorsementDetectionService;
    private final BusinessDateProvider businessDateProvider;

    /**
     * 构造追索权连带责任地图聚合服务并注入只读查询与规则协作者。
     *
     * <p>实现要点：按依赖倒置保存协作者引用，构造阶段不触发数据库或网络访问。
     *
     * @param businessMapper 票据主档及同包明细查询接口。
     * @param graphTraceMapper 保证、质押、背书、贴现、付款、追索及参与方名称只读聚合接口。
     * @param responsibilityService 既有追索责任顺序解析服务，用于保持候选顺位与入站处理器一致。
     * @param backEndorsementDetectionService 回头背书全血缘识别服务，用于叠加《票据法》第 69 条约束。
     * @param businessDateProvider 票交所当前营业日期提供者。
     */
    public RecourseLiabilityMapService(
        BusinessMapper businessMapper,
        GraphTraceMapper graphTraceMapper,
        RecourseResponsibilityService responsibilityService,
        BackEndorsementDetectionService backEndorsementDetectionService,
        BusinessDateProvider businessDateProvider
    ) {
        this.businessMapper = businessMapper;
        this.graphTraceMapper = graphTraceMapper;
        this.responsibilityService = responsibilityService;
        this.backEndorsementDetectionService = backEndorsementDetectionService;
        this.businessDateProvider = businessDateProvider;
    }

    /**
     * 为指定票据主键构建追索权连带责任地图响应对象。
     *
     * <p>实现要点：先加载目标子票与全包血缘，判定工作模式（实战/预演/复盘/风控锁定），
     * 依次收集基本当事人、有效保证、有效质押、血缘背书与最新贴现参与方，再叠加
     * {@link RecourseResponsibilityService} 合法候选链、《票据法》第 69 条回头票规则及
     * {@code sim_recourse} 真实追索清偿状态，最终按绿盾→追索中→已清偿→受限盾有序组装返回。
     *
     * @param billId 目标票据主档主键。
     * @return 包含 {@code summary}、{@code backEndorsement}、{@code recourser}、{@code shields}
     *     与 {@code recourseHistory} 的只读视图；票据不存在时返回 {@code null}。
     */
    public Map<String, Object> buildForBill(Long billId) {
        if (billId == null) {
            return null;
        }
        BillRecord anchor = businessMapper.findBillDetailById(billId);
        if (anchor == null) {
            anchor = businessMapper.findBillById(billId);
        }
        if (anchor == null) {
            return null;
        }

        String packageNo = anchor.getPackageNo();
        List<BillRecord> packageBills = loadPackageBills(packageNo, anchor);
        Map<Long, BillRecord> billById = indexBillsById(packageBills);
        List<BillRecord> lineage = buildLineage(anchor, billById);
        Set<Long> lineageBillIds = collectBillIds(lineage);
        BillRecord root = lineage.isEmpty() ? anchor : lineage.get(0);

        PartyDirectory directory = loadPartyDirectory();
        Map<String, String> nameIndex = buildNameIndex(directory);

        List<EndorsementRecord> packageEndorsements =
            safeList(graphTraceMapper.findEndorsementsByPackageNo(packageNo));
        List<GuaranteeRecord> packageGuarantees =
            safeList(graphTraceMapper.findGuaranteesByPackageNo(packageNo));
        List<PledgeRecord> packagePledges =
            safeList(graphTraceMapper.findPledgesByPackageNo(packageNo));
        List<DiscountRecord> packageDiscounts =
            safeList(graphTraceMapper.findDiscountsByPackageNo(packageNo));
        List<PaymentRecord> packagePayments =
            safeList(graphTraceMapper.findPaymentsByPackageNo(packageNo));
        List<RecourseRecord> packageRecourses =
            safeList(graphTraceMapper.findRecoursesByPackageNo(packageNo));
        List<Map<String, Object>> packageTradeDeals =
            safeList(graphTraceMapper.findTradeDealsWithBillByPackageNo(packageNo));
        List<Map<String, Object>> packageRediscounts =
            safeList(graphTraceMapper.findRediscountAppliesWithBillByPackageNo(packageNo));

        BackEndorsementDetectionService.BackEndorsementReport backReport =
            backEndorsementDetectionService == null
                ? BackEndorsementDetectionService.BackEndorsementReport.empty()
                : backEndorsementDetectionService.analyzeInPackage(
                    anchor,
                    packageBills,
                    packageEndorsements,
                    nameIndex
                );

        LocalDate businessDate = businessDateProvider.currentDate();
        String anchorSubrange = formatSubrange(anchor.getRangeStartNo(), anchor.getRangeEndNo());

        List<EndorsementRecord> lineageEndorsements = filterLineageEndorsements(lineage, packageEndorsements);
        List<GuaranteeRecord> activeGuarantees = filterLineageActiveGuarantees(lineage, packageGuarantees);
        PledgeRecord activePledge = findActivePledge(anchor, lineage, packagePledges);
        List<PledgeRecord> releasedPledges = filterReleasedPledges(lineage, packagePledges);
        DiscountRecord latestDiscount = findLatestDiscount(lineage, packageDiscounts);
        List<PaymentRecord> billPayments = filterBillPayments(anchor, anchorSubrange, packagePayments);
        List<RecourseRecord> billRecourses = filterBillRecourses(anchor, anchorSubrange, lineage, packageRecourses);
        List<Map<String, Object>> billTradeDeals = filterBillTradeRows(anchor, packageTradeDeals);
        List<Map<String, Object>> billRediscounts = filterBillRediscountRows(anchor, packageRediscounts);

        // 1. 判定双工作模式与推荐追索类型
        ModeDecision modeDecision = evaluateMode(anchor, billPayments, billRecourses);

        // 2. 解析当前持票人（追索发起方）
        String holderParticipantCode = firstNonBlank(
            anchor.getCurrentHolderParticipantCode(),
            anchor.getCurrentHolderChannelCode()
        );
        String holderIdentifier = firstNonBlank(
            anchor.getCurrentHolderParticipantIdentifier(),
            holderParticipantCode
        );
        String holderChannelCode = resolveChannelCode(
            anchor.getCurrentHolderChannelCode(),
            holderParticipantCode,
            directory
        );
        String holderIdentity = normalizeIdentity(holderParticipantCode, holderIdentifier);
        String holderPartyKey = partyKey(holderIdentifier, holderParticipantCode);
        PartyProfile holderProfile = resolvePartyProfile(
            holderChannelCode,
            holderParticipantCode,
            holderIdentifier,
            anchor.getCurrentHolderName(),
            directory
        );

        // 3. 调用既有 RecourseResponsibilityService 计算权威合法候选链
        List<RecourseCandidate> resolvedCandidates = resolveCandidatesSafely(
            anchor,
            holderParticipantCode,
            holderIdentifier
        );
        Map<String, CandidateOrder> eligibleByIdentity = new LinkedHashMap<String, CandidateOrder>();
        Map<String, CandidateOrder> eligibleByPartyKey = new LinkedHashMap<String, CandidateOrder>();
        int rank = 1;
        for (RecourseCandidate candidate : resolvedCandidates) {
            CandidateOrder order = new CandidateOrder(rank++, candidate);
            String idKey = normalizeIdentity(candidate.getParticipantCode(), candidate.getIdentifier());
            if (!eligibleByIdentity.containsKey(idKey)) {
                eligibleByIdentity.put(idKey, order);
            }
            String pk = partyKey(candidate.getIdentifier(), candidate.getParticipantCode());
            if (pk != null && !eligibleByPartyKey.containsKey(pk)) {
                eligibleByPartyKey.put(pk, order);
            }
        }

        // 4. 计算回头票《票据法》第 69 条当前持票人受限集与再追索后手受限集
        String currentReturnType = resolveCurrentReturnType(backReport);
        Set<String> backLoopSubsequentKeys = collectSubsequentPartyKeys(
            lineageEndorsements,
            holderPartyKey
        );
        boolean recourserWasPriorEndorser = hasAppearedAsEndorser(lineageEndorsements, holderPartyKey);

        Set<String> pledgeeKeys = new HashSet<String>();
        if (activePledge != null) {
            addPartyKeys(
                pledgeeKeys,
                activePledge.getPledgeeParticipantCode(),
                activePledge.getPledgeeParticipantIdentifier()
            );
        }
        Set<String> coGuarantorKeys = collectCoGuarantorKeys(
            activeGuarantees,
            holderParticipantCode,
            holderIdentifier
        );

        boolean limitedRecourse = "OP01".equals(anchor.getRecourseScope());
        String acceptorPartyKey = partyKey(
            root.getAcceptorParticipantIdentifier(),
            root.getAcceptorParticipantCode()
        );
        Set<String> acceptorGuarantorKeys = collectAcceptorGuarantorKeys(
            activeGuarantees,
            root.getAcceptorParticipantIdentifier(),
            root.getAcceptorParticipantCode()
        );

        // 5. 判定 CPES 贴现前/贴现后追索阶段
        RecourseStageInfo stageInfo = evaluateRecourseStage(
            latestDiscount,
            holderPartyKey,
            billRecourses
        );

        // 6. 收集全血缘相关当事方（含全量背书链、保证、质押、贴现全角色与贴现后同业交易前手）
        Map<String, ShieldDraft> drafts = new LinkedHashMap<String, ShieldDraft>();
        collectAllRelatedParties(
            drafts,
            anchor,
            root,
            resolvedCandidates,
            activeGuarantees,
            activePledge,
            releasedPledges,
            lineageEndorsements,
            latestDiscount,
            billTradeDeals,
            billRediscounts,
            directory
        );

        // 7. 索引本子票真实追索记录（过滤 CANCELED）
        Map<String, RecourseRecord> activeRecourseByKey = new HashMap<String, RecourseRecord>();
        Map<String, RecourseRecord> settledRecourseByKey = new HashMap<String, RecourseRecord>();
        for (RecourseRecord r : billRecourses) {
            if (r == null || "CANCELED".equalsIgnoreCase(r.getRecourseStatus())) {
                continue;
            }
            String pk = partyKey(r.getRecourseeIdentifier(), r.getRecourseeParticipantCode());
            if (pk == null) {
                continue;
            }
            if (ACTIVE_RECOURSE_STATUSES.contains(r.getRecourseStatus())) {
                activeRecourseByKey.put(pk, r);
            } else if (SETTLED_RECOURSE_STATUSES.contains(r.getRecourseStatus())) {
                settledRecourseByKey.put(pk, r);
            }
        }

        // 7. 逐一判定盾牌状态与精准规则文案
        List<Map<String, Object>> eligibleShields = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> activeShields = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> settledShields = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> restrictedShields = new ArrayList<Map<String, Object>>();

        for (ShieldDraft draft : drafts.values()) {
            String draftIdentity = normalizeIdentity(draft.participantCode, draft.identifier);
            String draftPartyKey = partyKey(draft.identifier, draft.participantCode);
            boolean isSelf = sameParty(draftIdentity, draftPartyKey, holderIdentity, holderPartyKey);

            // 追索人自身单独作为左侧主节点展示，不再重复放进右侧受限列表（除非确需展示）
            if (isSelf) {
                continue;
            }

            RecourseRecord activeRec = draftPartyKey == null ? null : activeRecourseByKey.get(draftPartyKey);
            RecourseRecord settledRec = draftPartyKey == null ? null : settledRecourseByKey.get(draftPartyKey);
            CandidateOrder candidateOrder = matchCandidateOrder(
                draftIdentity,
                draftPartyKey,
                eligibleByIdentity,
                eligibleByPartyKey
            );

            String backRestriction = evaluateBackEndorsementRestriction(
                currentReturnType,
                draft,
                draftPartyKey,
                acceptorPartyKey,
                backLoopSubsequentKeys
            );

            String status;
            String statusLabel;
            String reason;
            Integer priority = null;
            Long recourseId = null;
            BigDecimal recourseAmount = null;
            Long businessCaseId = draft.businessCaseId;
            Long messageInstanceId = draft.messageInstanceId;

            if (activeRec != null) {
                status = SHIELD_IN_PROGRESS;
                statusLabel = "追索中";
                recourseId = activeRec.getId();
                recourseAmount = activeRec.getRecourseAmount();
                businessCaseId = activeRec.getBusinessCaseId();
                messageInstanceId = activeRec.getApplicationMessageInstanceId();
                reason = "已向该主体发出 " + defaultText(activeRec.getRecourseType(), "BC14")
                    + " 追索通知，等待对方发起 NES.013 同意清偿";
            } else if (settledRec != null) {
                status = SHIELD_SETTLED;
                statusLabel = "已清偿";
                recourseId = settledRec.getId();
                recourseAmount = settledRec.getRecourseAmount();
                businessCaseId = settledRec.getBusinessCaseId();
                messageInstanceId = settledRec.getApplicationMessageInstanceId();
                reason = "该责任主体已完成追索清偿（状态：" + settledRec.getRecourseStatus() + "）";
            } else if (backRestriction != null) {
                status = SHIELD_RESTRICTED;
                statusLabel = "规则受限";
                reason = backRestriction;
            } else if (candidateOrder != null) {
                status = SHIELD_ELIGIBLE;
                statusLabel = "可直接追索";
                priority = candidateOrder.priority;
                reason = buildEligibleReason(draft, limitedRecourse, stageInfo);
            } else {
                status = SHIELD_RESTRICTED;
                statusLabel = "规则受限";
                reason = buildRestrictedReason(
                    draft,
                    draftPartyKey,
                    limitedRecourse,
                    acceptorPartyKey,
                    acceptorGuarantorKeys,
                    pledgeeKeys,
                    coGuarantorKeys,
                    recourserWasPriorEndorser,
                    backLoopSubsequentKeys,
                    latestDiscount,
                    stageInfo
                );
            }

            boolean isOnlineAutoClear = isOnlineRecoveryTarget(draft.roleCode, stageInfo);
            Map<String, Object> shieldMap = new LinkedHashMap<String, Object>();
            shieldMap.put("priority", priority);
            shieldMap.put("status", status);
            shieldMap.put("statusLabel", statusLabel);
            shieldMap.put("roleCode", draft.roleCode);
            shieldMap.put("roleLabel", roleLabelFor(draft.roleCode));
            shieldMap.put("stageTag", stageTagFor(draft.roleCode, isOnlineAutoClear));
            shieldMap.put("autoClear", isOnlineAutoClear);
            shieldMap.put("sourceType", draft.sourceType);
            shieldMap.put("sourceLabel", draft.sourceLabel);
            shieldMap.put("name", draft.profile.name);
            shieldMap.put("shortName", draft.profile.shortName);
            shieldMap.put("partyType", draft.profile.partyType);
            shieldMap.put("channelCode", draft.channelCode);
            shieldMap.put("participantCode", draft.participantCode);
            shieldMap.put("identifier", draft.identifier);
            shieldMap.put("initiationParticipantCode", draft.profile.initiationParticipantCode);
            shieldMap.put("reason", reason);
            shieldMap.put("recourseId", recourseId);
            shieldMap.put("recourseAmount", recourseAmount);
            shieldMap.put("businessCaseId", businessCaseId);
            shieldMap.put("messageInstanceId", messageInstanceId);

            if (SHIELD_ELIGIBLE.equals(status)) {
                eligibleShields.add(shieldMap);
            } else if (SHIELD_IN_PROGRESS.equals(status)) {
                activeShields.add(shieldMap);
            } else if (SHIELD_SETTLED.equals(status)) {
                settledShields.add(shieldMap);
            } else {
                restrictedShields.add(shieldMap);
            }
        }

        Collections.sort(eligibleShields, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                Integer pa = (Integer) a.get("priority");
                Integer pb = (Integer) b.get("priority");
                return Integer.compare(pa == null ? 999 : pa, pb == null ? 999 : pb);
            }
        });

        // 重新连续编号绿盾顺位与全局盾牌 ID
        int normalizedPriority = 1;
        for (Map<String, Object> shield : eligibleShields) {
            shield.put("priority", normalizedPriority++);
        }
        List<Map<String, Object>> allShields = new ArrayList<Map<String, Object>>();
        allShields.addAll(eligibleShields);
        allShields.addAll(activeShields);
        allShields.addAll(settledShields);
        allShields.addAll(restrictedShields);
        for (int i = 0; i < allShields.size(); i++) {
            allShields.get(i).put("id", "SHIELD-" + (i + 1));
        }

        // 若实战模式下因回头票第69条或其他约束导致已无可追索绿盾，补充提示并关闭立即发起
        boolean effectiveCanInitiate = modeDecision.canInitiateNow && !eligibleShields.isEmpty();
        String eligibilityReason = modeDecision.eligibilityReason;
        if (modeDecision.canInitiateNow && eligibleShields.isEmpty()) {
            eligibilityReason = currentReturnType != null
                ? "当前持票人受《票据法》第69条回头票约束，暂无可发起追索的合法前手"
                : "当前票据暂未找到可发起追索的合法被追索人";
        }

        Map<String, Object> summary = new LinkedHashMap<String, Object>();
        summary.put("billId", anchor.getId());
        summary.put("packageNo", anchor.getPackageNo());
        summary.put("subrangeText", anchorSubrange);
        summary.put("rangeShort", formatRangeShort(anchor.getRangeStartNo(), anchor.getRangeEndNo()));
        summary.put("billType", anchor.getBillType());
        summary.put("faceAmount", anchor.getFaceAmount());
        summary.put("billStatus", anchor.getBillStatus());
        summary.put("circulationFlag", anchor.getCirculationFlag());
        summary.put("recourseScope", defaultText(anchor.getRecourseScope(), "OP00"));
        summary.put(
            "recourseScopeLabel",
            limitedRecourse ? "有限追索（仅限承兑人及其保证人）" : "全额追索（无限制）"
        );
        summary.put("dueDate", anchor.getDueDate() != null ? anchor.getDueDate().toString() : null);
        summary.put("businessDate", businessDate != null ? businessDate.toString() : null);
        summary.put("mode", modeDecision.mode);
        summary.put("modeLabel", modeDecision.modeLabel);
        summary.put("recourseStage", stageInfo.stageCode);
        summary.put("recourseStageLabel", stageInfo.stageLabel);
        summary.put("recourseStageNotice", stageInfo.stageNotice);
        summary.put("canInitiateNow", effectiveCanInitiate);
        summary.put("recommendedCategory", modeDecision.recommendedCategory);
        summary.put("eligibilityReason", eligibilityReason);
        summary.put("eligibleCount", eligibleShields.size());
        summary.put("inProgressCount", activeShields.size());
        summary.put("settledCount", settledShields.size());
        summary.put("restrictedCount", restrictedShields.size());

        Map<String, Object> recourserMap = new LinkedHashMap<String, Object>();
        recourserMap.put("name", holderProfile.name);
        recourserMap.put("shortName", holderProfile.shortName);
        recourserMap.put("partyType", holderProfile.partyType);
        recourserMap.put("channelCode", holderChannelCode);
        recourserMap.put("participantCode", holderParticipantCode);
        recourserMap.put("identifier", holderIdentifier);
        recourserMap.put("initiationParticipantCode", holderProfile.initiationParticipantCode);
        recourserMap.put(
            "roleSummary",
            buildHolderRoleSummary(anchor, root, holderPartyKey, activePledge, backReport)
        );

        List<Map<String, Object>> historyRows = buildRecourseHistory(billRecourses, directory, root);

        Map<String, Object> response = new LinkedHashMap<String, Object>();
        response.put("summary", summary);
        response.put("backEndorsement", backReport.toMap());
        response.put("recourser", recourserMap);
        response.put("shields", allShields);
        response.put("recourseHistory", historyRows);
        return response;
    }

    /**
     * 读取目标票据所属整包的全部子票记录，确保拆票血缘回溯有完整上下文。
     *
     * <p>实现要点：优先读取带参与方中文名的明细查询，缺失时回退基础票据查询或单票列表。
     *
     * @param packageNo 30 位票据包号。
     * @param anchor 当前锚定子票记录。
     * @return 同包全部子票列表，至少包含 {@code anchor}。
     */
    private List<BillRecord> loadPackageBills(String packageNo, BillRecord anchor) {
        if (!notBlank(packageNo)) {
            return Collections.singletonList(anchor);
        }
        List<BillRecord> bills = businessMapper.findBillDetailsByPackageNo(packageNo);
        if (bills == null || bills.isEmpty()) {
            bills = businessMapper.findBillsByPackageNo(packageNo);
        }
        return (bills == null || bills.isEmpty()) ? Collections.singletonList(anchor) : bills;
    }

    /**
     * 按主键索引同包全部子票记录。
     *
     * <p>实现要点：遍历列表建立 {@code id -> BillRecord} 映射，忽略空记录和空主键。
     *
     * @param bills 同包全部子票列表。
     * @return 主键到票据主档的索引映射。
     */
    private Map<Long, BillRecord> indexBillsById(List<BillRecord> bills) {
        Map<Long, BillRecord> map = new LinkedHashMap<Long, BillRecord>();
        for (BillRecord b : bills) {
            if (b != null && b.getId() != null) {
                map.put(b.getId(), b);
            }
        }
        return map;
    }

    /**
     * 沿 {@code parentBillId} 回溯从原始整包到当前子票的完整血缘链。
     *
     * <p>实现要点：使用 {@code visited} 防止异常数据形成环路，最终反转为从根票到当前子票的时间正序。
     *
     * @param anchor 目标子票。
     * @param billById 同包票据主键索引。
     * @return 从原始根票到目标子票的血缘列表。
     */
    private List<BillRecord> buildLineage(BillRecord anchor, Map<Long, BillRecord> billById) {
        List<BillRecord> lineage = new ArrayList<BillRecord>();
        Set<Long> visited = new HashSet<Long>();
        BillRecord cursor = anchor.getId() != null && billById.containsKey(anchor.getId())
            ? billById.get(anchor.getId())
            : anchor;
        while (cursor != null && (cursor.getId() == null || visited.add(cursor.getId()))) {
            lineage.add(cursor);
            Long pid = cursor.getParentBillId();
            cursor = (pid != null && billById.containsKey(pid)) ? billById.get(pid) : null;
        }
        Collections.reverse(lineage);
        return lineage;
    }

    /**
     * 收集血缘链中全部非空票据主键集合。
     *
     * <p>实现要点：用于快速过滤属于当前子票及其父代整包的业务历史记录。
     *
     * @param lineage 根票到当前子票的血缘列表。
     * @return 血缘票据主键集合。
     */
    private Set<Long> collectBillIds(List<BillRecord> lineage) {
        Set<Long> ids = new LinkedHashSet<Long>();
        for (BillRecord b : lineage) {
            if (b != null && b.getId() != null) {
                ids.add(b.getId());
            }
        }
        return ids;
    }

    /**
     * 过滤沿血缘链生效的已签收背书记录（父代仅保留拆票前的背书）。
     *
     * <p>实现要点：复用与 {@link BackEndorsementDetectionService} 一致的 {@code splitBusinessCaseId} 截断规则，
     * 避免把父票拆分剩余部分后续发生的背书误计入当前子票前手。
     *
     * @param lineage 根票到目标子票的血缘链。
     * @param packageEndorsements 整包背书记录列表。
     * @return 按发生顺序排列的当前子票生效背书链。
     */
    private List<EndorsementRecord> filterLineageEndorsements(
        List<BillRecord> lineage,
        List<EndorsementRecord> packageEndorsements
    ) {
        Map<Long, List<EndorsementRecord>> byBillId = new HashMap<Long, List<EndorsementRecord>>();
        for (EndorsementRecord e : packageEndorsements) {
            if (e == null || !"ACCEPTED".equalsIgnoreCase(e.getApplicationStatus()) || e.getBillId() == null) {
                continue;
            }
            List<EndorsementRecord> list = byBillId.get(e.getBillId());
            if (list == null) {
                list = new ArrayList<EndorsementRecord>();
                byBillId.put(e.getBillId(), list);
            }
            list.add(e);
        }
        for (List<EndorsementRecord> list : byBillId.values()) {
            Collections.sort(list, new Comparator<EndorsementRecord>() {
                @Override
                public int compare(EndorsementRecord a, EndorsementRecord b) {
                    return Long.compare(a.getId() == null ? 0L : a.getId(), b.getId() == null ? 0L : b.getId());
                }
            });
        }
        List<EndorsementRecord> result = new ArrayList<EndorsementRecord>();
        for (int i = 0; i < lineage.size(); i++) {
            BillRecord node = lineage.get(i);
            List<EndorsementRecord> list = node.getId() == null ? null : byBillId.get(node.getId());
            if (list == null) {
                continue;
            }
            Long cutoffCaseId = (i + 1 < lineage.size()) ? lineage.get(i + 1).getSplitBusinessCaseId() : null;
            for (EndorsementRecord e : list) {
                if (cutoffCaseId != null && e.getBusinessCaseId() != null && e.getBusinessCaseId() > cutoffCaseId) {
                    continue;
                }
                result.add(e);
            }
        }
        return result;
    }

    /**
     * 过滤属于当前子票及其父代血缘的有效保证记录。
     *
     * <p>实现要点：只保留 {@code applicationStatus = 'ACTIVE'} 的记录，父代节点按拆票案例号截断。
     *
     * @param lineage 根票到目标子票的血缘链。
     * @param packageGuarantees 整包保证记录列表。
     * @return 对当前子票生效的保证记录列表。
     */
    private List<GuaranteeRecord> filterLineageActiveGuarantees(
        List<BillRecord> lineage,
        List<GuaranteeRecord> packageGuarantees
    ) {
        Map<Long, List<GuaranteeRecord>> byBillId = new HashMap<Long, List<GuaranteeRecord>>();
        for (GuaranteeRecord g : packageGuarantees) {
            if (g == null || !"ACTIVE".equalsIgnoreCase(g.getApplicationStatus()) || g.getBillId() == null) {
                continue;
            }
            List<GuaranteeRecord> list = byBillId.get(g.getBillId());
            if (list == null) {
                list = new ArrayList<GuaranteeRecord>();
                byBillId.put(g.getBillId(), list);
            }
            list.add(g);
        }
        List<GuaranteeRecord> result = new ArrayList<GuaranteeRecord>();
        for (int i = 0; i < lineage.size(); i++) {
            BillRecord node = lineage.get(i);
            List<GuaranteeRecord> list = node.getId() == null ? null : byBillId.get(node.getId());
            if (list == null) {
                continue;
            }
            Long cutoffCaseId = (i + 1 < lineage.size()) ? lineage.get(i + 1).getSplitBusinessCaseId() : null;
            for (GuaranteeRecord g : list) {
                if (cutoffCaseId != null && g.getBusinessCaseId() != null && g.getBusinessCaseId() > cutoffCaseId) {
                    continue;
                }
                result.add(g);
            }
        }
        return result;
    }

    /**
     * 查找当前子票上的有效质押记录（优先本子票，次选父代拆票前整包质押）。
     *
     * <p>实现要点：筛选 {@code applicationStatus = 'ACTIVE'} 且归属当前子票或父代拆票前血缘的质押，
     * 严格按 {@code splitBusinessCaseId} 截断，避免父票余票在拆票之后发生的质押串入已拆出子票。
     *
     * @param anchor 目标子票。
     * @param lineage 根票到当前子票的血缘链。
     * @param packagePledges 整包质押记录列表。
     * @return 当前有效质押记录；无有效质押时返回 {@code null}。
     */
    private PledgeRecord findActivePledge(
        BillRecord anchor,
        List<BillRecord> lineage,
        List<PledgeRecord> packagePledges
    ) {
        Map<Long, Long> cutoffByBillId = buildLineageCutoffMap(lineage);
        PledgeRecord direct = null;
        PledgeRecord ancestor = null;
        for (PledgeRecord p : packagePledges) {
            if (p == null || !"ACTIVE".equalsIgnoreCase(p.getApplicationStatus())) {
                continue;
            }
            if (anchor.getId() != null && anchor.getId().equals(p.getBillId())) {
                direct = p;
            } else if ("已质押".equals(anchor.getCirculationFlag())
                && isWithinLineageCutoff(p.getBillId(), p.getBusinessCaseId(), cutoffByBillId)) {
                ancestor = p;
            }
        }
        return direct != null ? direct : ancestor;
    }

    /**
     * 过滤血缘链上已解除质押的历史质押记录，用于在责任地图中标注已解质押的质权人不可被追索。
     *
     * <p>实现要点：筛选 {@code applicationStatus = 'RELEASED'} 且落入本子票或父代拆票前截断范围内的记录，
     * 避免父票余票在拆票之后发生的质押/解质押串入当前子票。
     *
     * @param lineage 根票到当前子票的血缘链。
     * @param packagePledges 整包质押记录列表。
     * @return 已解除的历史质押记录列表。
     */
    private List<PledgeRecord> filterReleasedPledges(
        List<BillRecord> lineage,
        List<PledgeRecord> packagePledges
    ) {
        Map<Long, Long> cutoffByBillId = buildLineageCutoffMap(lineage);
        List<PledgeRecord> result = new ArrayList<PledgeRecord>();
        for (PledgeRecord p : packagePledges) {
            if (p != null
                && "RELEASED".equalsIgnoreCase(p.getApplicationStatus())
                && isWithinLineageCutoff(p.getBillId(), p.getBusinessCaseId(), cutoffByBillId)) {
                result.add(p);
            }
        }
        return result;
    }

    /**
     * 过滤与当前子票区间重叠的有效同业交易成交记录（转贴现 BT01、质押/买断式回购 BT02/BT03）。
     *
     * <p>实现要点：排除已失败/撤销的交易单，并按子票区间重叠判断确保只纳入覆盖当前子票的同业交易前手。
     *
     * @param anchor 目标子票主档。
     * @param rows 整包关联交易成交行列表。
     * @return 覆盖当前子票的有效交易成交行列表。
     */
    private List<Map<String, Object>> filterBillTradeRows(
        BillRecord anchor,
        List<Map<String, Object>> rows
    ) {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> row : rows) {
            if (row == null) {
                continue;
            }
            String status = toText(rowValue(row, "deal_status"));
            if ("FAILED".equalsIgnoreCase(status)
                || "CANCELED".equalsIgnoreCase(status)
                || "VOIDED".equalsIgnoreCase(status)
                || "TERMINATED".equalsIgnoreCase(status)) {
                continue;
            }
            String subrange = toText(rowValue(row, "subrange"));
            if (subrangeOverlaps(anchor, subrange)) {
                result.add(row);
            }
        }
        return result;
    }

    /**
     * 过滤与当前子票区间重叠的已成交再贴现申请记录（RBT01 买断 / RBT02 质押式回购）。
     *
     * <p>实现要点：仅保留 {@code apply_status = 'DEAL_DONE'} 且区间覆盖当前子票的再贴现记录。
     *
     * @param anchor 目标子票主档。
     * @param rows 整包关联再贴现申请行列表。
     * @return 覆盖当前子票的已成交再贴现记录列表。
     */
    private List<Map<String, Object>> filterBillRediscountRows(
        BillRecord anchor,
        List<Map<String, Object>> rows
    ) {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> row : rows) {
            if (row == null) {
                continue;
            }
            String status = toText(rowValue(row, "apply_status"));
            if (!"DEAL_DONE".equalsIgnoreCase(status)) {
                continue;
            }
            String subrange = toText(rowValue(row, "subrange"));
            if (subrangeOverlaps(anchor, subrange)) {
                result.add(row);
            }
        }
        return result;
    }

    /**
     * 判断给定交易/再贴现子票区间字符串是否与目标子票区间存在交集。
     *
     * <p>实现要点：任一方为空或整包 {@code "0"} 视为覆盖；否则解析 {@code start,end} 闭合区间做端点重叠判定。
     *
     * @param anchor 目标子票。
     * @param subrange 候选业务记录的子票区间文本。
     * @return 区间重叠返回 {@code true}。
     */
    private boolean subrangeOverlaps(BillRecord anchor, String subrange) {
        if (anchor.getRangeStartNo() == null
            || anchor.getRangeEndNo() == null
            || !notBlank(subrange)
            || "0".equals(subrange.trim())) {
            return true;
        }
        String[] parts = subrange.trim().split(",");
        if (parts.length != 2) {
            return true;
        }
        try {
            long s = Long.parseLong(parts[0].trim());
            long e = Long.parseLong(parts[1].trim());
            if (s == 0L && e == 0L) {
                return true;
            }
            return s <= anchor.getRangeEndNo() && e >= anchor.getRangeStartNo();
        } catch (NumberFormatException ex) {
            return true;
        }
    }

    /**
     * 依据 CPES 非交易分册 §2.12 与业务指南 §7.2 判定当前票据所处的贴现前/贴现后追索阶段。
     *
     * <p>实现要点：区分未贴现/已赎回（贴现前追索）、保证增信行/贴现保证人追偿贴现行（场景 2/3）、
     * 贴现行追索前手（场景 4）、非贴现机构线上追偿（场景 1）与线上追偿清算失败后穿透贴现前前手（场景 8）。
     *
     * @param latestDiscount 血缘最新贴现记录，未贴现时为 {@code null}。
     * @param holderPartyKey 当前持票人主体键。
     * @param billRecourses 关联追索记录列表。
     * @return CPES 追索阶段结构化描述。
     */
    private RecourseStageInfo evaluateRecourseStage(
        DiscountRecord latestDiscount,
        String holderPartyKey,
        List<RecourseRecord> billRecourses
    ) {
        if (latestDiscount == null || "REDEEMED".equals(latestDiscount.getBusinessStatus())) {
            return new RecourseStageInfo(
                "PRE_DISCOUNT",
                "贴现前追索（NES.012 协议清偿）",
                "未贴现/已赎回票据可向有效保证人、全血缘背书链各前手、承兑人及出票人任意跳跃追索，由被追索人发起 NES.013 同意清偿"
            );
        }
        String investorKey = partyKey(
            latestDiscount.getInvestorParticipantIdentifier(),
            latestDiscount.getInvestorParticipantCode()
        );
        String enhancerKey = partyKey(
            latestDiscount.getGuaranteeEnhancerParticipantIdentifier(),
            latestDiscount.getGuaranteeEnhancerParticipantCode()
        );
        String discGuarantorKey = partyKey(
            latestDiscount.getDiscountGuarantorParticipantIdentifier(),
            latestDiscount.getDiscountGuarantorParticipantCode()
        );
        if (holderPartyKey != null
            && (holderPartyKey.equals(enhancerKey) || holderPartyKey.equals(discGuarantorKey))) {
            return new RecourseStageInfo(
                "POST_DISCOUNT_GUARANTOR",
                "贴现后追偿 · 场景(2)/(3)（免应答自动清算）",
                "保证增信行或贴现保证人发起追偿时，仅向贴现行（贴入人）追偿且无需对方应答，由票交所直接发起清算"
            );
        }
        if (holderPartyKey != null && holderPartyKey.equals(investorKey)) {
            return new RecourseStageInfo(
                "POST_DISCOUNT_INSTITUTION",
                "贴现行追索前手 · 场景(4)",
                "贴现行（贴入人）可向直接前手贴现申请人（贴出人）及贴现前全部背书人、保证人、承兑人、出票人发起 NES.012 追索"
            );
        }
        boolean hasOnlineClearingFailure = false;
        for (RecourseRecord r : billRecourses) {
            if (r == null || !"CLEARING_FAILED".equalsIgnoreCase(r.getRecourseStatus())) {
                continue;
            }
            String rk = partyKey(r.getRecourseeIdentifier(), r.getRecourseeParticipantCode());
            if (rk != null
                && (rk.equals(investorKey) || rk.equals(enhancerKey) || rk.equals(discGuarantorKey))) {
                hasOnlineClearingFailure = true;
                break;
            }
        }
        if (hasOnlineClearingFailure) {
            return new RecourseStageInfo(
                "POST_DISCOUNT_PENETRATE",
                "贴现后穿透追索 · 场景(8)",
                "线上追偿贴入人/增信行已出现清算失败，按《业务指南》§7.2 第9条已解锁向贴现申请人及贴现前各前手发起 NES.012 追索；同业转贴现前手免责"
            );
        }
        return new RecourseStageInfo(
            "POST_DISCOUNT_ONLINE",
            "贴现后线上追偿 · 场景(1)",
            "已贴现票据优先按「保证增信行 → 贴入人 → 贴现保证人」顺序线上追偿（免应答自动清算）；清算失败后可穿透追索贴入人各前手；同业转贴现前手免责"
        );
    }

    /**
     * 判断指定角色在当前追索阶段是否属于 CPES 免应答自动清算的线上追偿对象（场景 1/2/3）。
     *
     * <p>实现要点：仅贴现后非贴现行持票阶段对保证增信行、贴现行与贴现保证人返回 {@code true}。
     *
     * @param roleCode 盾牌角色代码。
     * @param stageInfo 当前追索阶段信息。
     * @return 属于线上免应答追偿对象返回 {@code true}。
     */
    private boolean isOnlineRecoveryTarget(String roleCode, RecourseStageInfo stageInfo) {
        if (stageInfo == null) {
            return false;
        }
        boolean postDiscountNonInvestor = "POST_DISCOUNT_ONLINE".equals(stageInfo.stageCode)
            || "POST_DISCOUNT_PENETRATE".equals(stageInfo.stageCode)
            || "POST_DISCOUNT_GUARANTOR".equals(stageInfo.stageCode);
        if (!postDiscountNonInvestor) {
            return false;
        }
        return "GUARANTEE_ENHANCER".equals(roleCode)
            || "DISCOUNT_INSTITUTION".equals(roleCode)
            || "DISCOUNT_INVESTOR".equals(roleCode)
            || "DISCOUNT_GUARANTOR".equals(roleCode);
    }

    /**
     * 查找血缘链上最新生效的贴现记录。
     *
     * <p>实现要点：按 {@code ACTIVE / REDEEMED / OVERDUE} 状态过滤并严格执行父代拆票案例截断，
     * 防止父票余票在拆票后发生的贴现记录串入已拆出的独立子票。
     *
     * @param lineage 根票到当前子票的血缘链。
     * @param packageDiscounts 整包贴现记录列表。
     * @return 最新有效贴现记录；无贴现时返回 {@code null}。
     */
    private DiscountRecord findLatestDiscount(
        List<BillRecord> lineage,
        List<DiscountRecord> packageDiscounts
    ) {
        Map<Long, Long> cutoffByBillId = buildLineageCutoffMap(lineage);
        DiscountRecord latest = null;
        for (DiscountRecord d : packageDiscounts) {
            if (d == null
                || !isWithinLineageCutoff(d.getBillId(), d.getBusinessCaseId(), cutoffByBillId)
                || !VALID_DISCOUNT_STATUSES.contains(d.getBusinessStatus())) {
                continue;
            }
            if (latest == null || compareLong(d.getId(), latest.getId()) > 0) {
                latest = d;
            }
        }
        return latest;
    }

    /**
     * 过滤归属当前子票的提示付款或主动付款记录。
     *
     * <p>实现要点：按 {@code billId} 精确匹配或按子票区间文本匹配，避免误将同包其他子票的拒付状态套用到本子票。
     *
     * @param anchor 目标子票。
     * @param anchorSubrange 目标子票规范化区间字符串。
     * @param packagePayments 整包付款记录列表。
     * @return 归属当前子票的付款记录列表。
     */
    private List<PaymentRecord> filterBillPayments(
        BillRecord anchor,
        String anchorSubrange,
        List<PaymentRecord> packagePayments
    ) {
        List<PaymentRecord> result = new ArrayList<PaymentRecord>();
        for (PaymentRecord p : packagePayments) {
            if (p == null) {
                continue;
            }
            boolean matchById = anchor.getId() != null && anchor.getId().equals(p.getBillId());
            boolean matchByRange = anchorSubrange != null && anchorSubrange.equals(clean(p.getSubrange()));
            if (matchById || matchByRange) {
                result.add(p);
            }
        }
        return result;
    }

    /**
     * 过滤与当前子票相关的历史及在途追索记录。
     *
     * <p>实现要点：按当前子票主键、子票区间或父代拆票前血缘截断范围匹配，避免同包其他子票或父票余票的追索流水串入本子票。
     *
     * @param anchor 目标子票。
     * @param anchorSubrange 目标子票规范化区间字符串。
     * @param lineage 根票到当前子票的血缘链。
     * @param packageRecourses 整包追索记录列表。
     * @return 关联追索记录列表。
     */
    private List<RecourseRecord> filterBillRecourses(
        BillRecord anchor,
        String anchorSubrange,
        List<BillRecord> lineage,
        List<RecourseRecord> packageRecourses
    ) {
        Map<Long, Long> cutoffByBillId = buildLineageCutoffMap(lineage);
        List<RecourseRecord> result = new ArrayList<RecourseRecord>();
        for (RecourseRecord r : packageRecourses) {
            if (r == null) {
                continue;
            }
            boolean matchById = anchor.getId() != null && anchor.getId().equals(r.getBillId());
            boolean matchByRange = anchorSubrange != null && anchorSubrange.equals(clean(r.getSubrange()));
            boolean matchLineage = isWithinLineageCutoff(r.getBillId(), r.getBusinessCaseId(), cutoffByBillId);
            if (matchById || matchByRange || matchLineage) {
                result.add(r);
            }
        }
        return result;
    }

    /**
     * 构建血缘链各节点对应的父代拆票截断案例主键映射。
     *
     * <p>实现要点：父代节点映射到其直接子票的 {@code splitBusinessCaseId}，目标子票自身映射为 {@code null}（不截断）。
     *
     * @param lineage 根票到当前子票的血缘链。
     * @return {@code billId -> cutoffBusinessCaseId} 映射。
     */
    private Map<Long, Long> buildLineageCutoffMap(List<BillRecord> lineage) {
        Map<Long, Long> cutoffs = new HashMap<Long, Long>();
        for (int i = 0; i < lineage.size(); i++) {
            BillRecord node = lineage.get(i);
            if (node == null || node.getId() == null) {
                continue;
            }
            Long cutoff = (i + 1 < lineage.size()) ? lineage.get(i + 1).getSplitBusinessCaseId() : null;
            cutoffs.put(node.getId(), cutoff);
        }
        return cutoffs;
    }

    /**
     * 判断业务记录是否处于目标子票有效血缘（含父代拆票前截断）范围之内。
     *
     * <p>实现要点：父票在子票拆出之后（{@code businessCaseId > splitBusinessCaseId}）针对余票发生的事件不继承给已拆出子票。
     *
     * @param recordBillId 业务记录归属票据主键。
     * @param recordBusinessCaseId 业务记录案例主键。
     * @param cutoffByBillId 血缘截断映射。
     * @return 属于当前子票有效血缘历史返回 {@code true}。
     */
    private boolean isWithinLineageCutoff(
        Long recordBillId,
        Long recordBusinessCaseId,
        Map<Long, Long> cutoffByBillId
    ) {
        if (recordBillId == null || !cutoffByBillId.containsKey(recordBillId)) {
            return false;
        }
        Long cutoff = cutoffByBillId.get(recordBillId);
        return cutoff == null || recordBusinessCaseId == null || recordBusinessCaseId <= cutoff;
    }

    /**
     * 依据设计文档 2.2 节矩阵判定追索地图工作模式及推荐追索类别。
     *
     * <p>实现要点：严格按「已结清/终止 → 风控锁定 → 拒付/逾期/追索中实战 → 拒付预演」优先级判定，
     * 再追索场景优先沿用最近一次追索类别（BC14/BC15）。
     *
     * @param anchor 目标子票主档。
     * @param payments 目标子票付款记录。
     * @param recourses 目标子票追索记录。
     * @return 工作模式判定结论。
     */
    private ModeDecision evaluateMode(
        BillRecord anchor,
        List<PaymentRecord> payments,
        List<RecourseRecord> recourses
    ) {
        if (isOne(anchor.getSettledFlag())
            || "已结清".equals(anchor.getBillStatus())
            || "已终止".equals(anchor.getBillStatus())) {
            return new ModeDecision(
                MODE_CLOSED,
                "历史复盘",
                false,
                resolveRecommendedCategory(anchor, false, recourses),
                "票据已结清/终止，仅展示历史追索责任链复盘"
            );
        }
        if (isOne(anchor.getFrozenFlag())
            || isOne(anchor.getStopPaymentFlag())
            || (notBlank(anchor.getRiskStatus()) && !"RS00".equals(anchor.getRiskStatus()))) {
            return new ModeDecision(
                MODE_BLOCKED,
                "风控锁定",
                false,
                resolveRecommendedCategory(anchor, false, recourses),
                "票据处于冻结/止付/风险状态，按 CPES 规范当前暂停发起追索（下方为责任链预演）"
            );
        }

        boolean hasRefusedPayment = false;
        for (PaymentRecord p : payments) {
            if ("REJECTED".equalsIgnoreCase(p.getPaymentStatus())
                || "REFUSED".equalsIgnoreCase(p.getPaymentStatus())) {
                hasRefusedPayment = true;
                break;
            }
        }
        if (hasRefusedPayment) {
            String rec = resolveRecommendedCategory(anchor, true, recourses);
            String recLabel = "BC15".equals(rec) ? "BC15 非拒付追索" : "BC14 拒付追索";
            return new ModeDecision(
                MODE_ELIGIBLE,
                "实战追索模式",
                true,
                rec,
                "已触发拒付追索权（推荐 " + recLabel + "），点击任意绿盾即可发起 NES.012"
            );
        }
        if ("已到期".equals(anchor.getBillStatus())
            || "已拒付".equals(anchor.getBillStatus())
            || isOne(anchor.getOverdueFlag())
            || "追索中".equals(anchor.getCirculationFlag())) {
            return new ModeDecision(
                MODE_ELIGIBLE,
                "实战追索模式",
                true,
                resolveRecommendedCategory(anchor, false, recourses),
                "当前处于逾期/追索阶段，可向合法前手发起追索或再追索"
            );
        }
        return new ModeDecision(
            MODE_PREVIEW,
            "拒付预演模式",
            false,
            "BC14",
            "当前票据尚未拒付或到期，以下为「假设此刻发生拒付」的连带责任预演地图"
        );
    }

    /**
     * 推导当前票据推荐发起的追索业务种类（BC14 拒付追索 / BC15 非拒付追索）。
     *
     * <p>实现要点：若存在历史非取消追索（再追索场景），优先沿用最近一笔的追索类型以符合 CPES 规范；
     * 否则已拒付/已到期/逾期推荐 {@code BC14}，未到期追索推荐 {@code BC15}。
     *
     * @param anchor 目标子票。
     * @param hasRefusedPayment 是否存在已拒付提示付款记录。
     * @param recourses 关联追索记录列表。
     * @return {@code BC14} 或 {@code BC15}。
     */
    private String resolveRecommendedCategory(
        BillRecord anchor,
        boolean hasRefusedPayment,
        List<RecourseRecord> recourses
    ) {
        for (int i = recourses.size() - 1; i >= 0; i--) {
            RecourseRecord r = recourses.get(i);
            if (r != null
                && !"CANCELED".equalsIgnoreCase(r.getRecourseStatus())
                && ("BC14".equals(r.getRecourseType()) || "BC15".equals(r.getRecourseType()))) {
                return r.getRecourseType();
            }
        }
        if (hasRefusedPayment
            || "已到期".equals(anchor.getBillStatus())
            || "已拒付".equals(anchor.getBillStatus())
            || isOne(anchor.getOverdueFlag())) {
            return "BC14";
        }
        return "BC15";
    }

    /**
     * 安全调用既有 {@link RecourseResponsibilityService} 获取合法候选被追索人列表。
     *
     * <p>实现要点：无合法候选时捕获 {@link BusinessValidationException} 并返回空列表，
     * 避免把“当前无可追索对象”错误放大为接口 500。
     *
     * @param bill 目标子票。
     * @param holderParticipantCode 当前持票人参与者代码。
     * @param holderIdentifier 当前持票人主体识别代码。
     * @return 按责任优先级排序的合法候选列表；无候选时返回空列表。
     */
    private List<RecourseCandidate> resolveCandidatesSafely(
        BillRecord bill,
        String holderParticipantCode,
        String holderIdentifier
    ) {
        if (responsibilityService == null || !notBlank(holderParticipantCode)) {
            return Collections.emptyList();
        }
        try {
            RecourseResponsibilityService.Resolution resolution = responsibilityService.resolve(
                bill,
                holderParticipantCode,
                holderIdentifier,
                null
            );
            return resolution == null || resolution.getCandidates() == null
                ? Collections.<RecourseCandidate>emptyList()
                : resolution.getCandidates();
        } catch (BusinessValidationException ignored) {
            return Collections.emptyList();
        }
    }

    /**
     * 收集票据全血缘中的全部相关当事方，按主体去重并保留最高业务权重来源。
     *
     * <p>实现要点：先写入 {@link RecourseResponsibilityService} 解析出的候选方（保证核心顺位与来源精确），
     * 再补齐血缘保证人/被保证人、当前有效质押出质人/质权人、血缘全部已签收背书人、最新贴现贴出人/贴入行，
     * 以及基本当事人（承兑人、出票人、首手收款人），确保灰/红受限盾完整呈现。
     *
     * @param drafts 输出映射（按主体键去重并保持展示顺序）。
     * @param anchor 目标子票。
     * @param root 整包原始根票。
     * @param resolvedCandidates 既有责任服务返回的合法候选集。
     * @param activeGuarantees 血缘有效保证列表。
     * @param activePledge 当前有效质押记录。
     * @param lineageEndorsements 血缘已签收背书列表。
     * @param latestDiscount 血缘最新有效贴现记录。
     * @param directory 参与方名称索引目录。
     */
    private void collectAllRelatedParties(
        Map<String, ShieldDraft> drafts,
        BillRecord anchor,
        BillRecord root,
        List<RecourseCandidate> resolvedCandidates,
        List<GuaranteeRecord> activeGuarantees,
        PledgeRecord activePledge,
        List<PledgeRecord> releasedPledges,
        List<EndorsementRecord> lineageEndorsements,
        DiscountRecord latestDiscount,
        List<Map<String, Object>> billTradeDeals,
        List<Map<String, Object>> billRediscounts,
        PartyDirectory directory
    ) {
        // 优先索引保证、背书、贴现的案例/报文主键，便于后续钻取报文泳道
        Map<Long, GuaranteeRecord> guaranteeById = new HashMap<Long, GuaranteeRecord>();
        for (GuaranteeRecord g : activeGuarantees) {
            if (g.getId() != null) {
                guaranteeById.put(g.getId(), g);
            }
        }
        Map<Long, EndorsementRecord> endorsementById = new HashMap<Long, EndorsementRecord>();
        for (EndorsementRecord e : lineageEndorsements) {
            if (e.getId() != null) {
                endorsementById.put(e.getId(), e);
            }
        }

        // 1. 合法候选方（保持权威顺序）
        for (RecourseCandidate c : resolvedCandidates) {
            Long caseId = null;
            Long msgId = null;
            String sourceLabel = sourceLabelFor(c.getSourceType(), c.getPartyRole());
            if ("GUARANTEE".equals(c.getSourceType()) && c.getSourceId() != null) {
                GuaranteeRecord g = guaranteeById.get(c.getSourceId());
                if (g != null) {
                    caseId = g.getBusinessCaseId();
                    msgId = g.getApplicationMessageInstanceId();
                }
            } else if ("ENDORSEMENT".equals(c.getSourceType()) && c.getSourceId() != null) {
                EndorsementRecord e = endorsementById.get(c.getSourceId());
                if (e != null) {
                    caseId = e.getBusinessCaseId();
                    msgId = e.getApplicationMessageInstanceId();
                }
            } else if ("PLEDGE".equals(c.getSourceType()) && activePledge != null) {
                caseId = activePledge.getBusinessCaseId();
                msgId = activePledge.getApplicationMessageInstanceId();
            } else if ("DISCOUNT".equals(c.getSourceType()) && latestDiscount != null) {
                caseId = latestDiscount.getBusinessCaseId();
                msgId = latestDiscount.getApplicationMessageInstanceId();
            }
            putDraftIfAbsent(
                drafts,
                c.getPartyRole(),
                c.getSourceType(),
                sourceLabel,
                resolveChannelCode(c.getChannelCode(), c.getParticipantCode(), directory),
                c.getParticipantCode(),
                c.getIdentifier(),
                fallbackBillPartyName(c.getIdentifier(), c.getParticipantCode(), root),
                caseId,
                msgId,
                directory
            );
        }

        // 2. 有效保证人（含父代整包保证）
        for (GuaranteeRecord g : activeGuarantees) {
            putDraftIfAbsent(
                drafts,
                "GUARANTOR",
                "GUARANTEE",
                "NES.004 票据保证",
                resolveChannelCode(g.getGuarantorChannelCode(), g.getGuarantorParticipantCode(), directory),
                g.getGuarantorParticipantCode(),
                g.getGuarantorParticipantIdentifier(),
                fallbackBillPartyName(g.getGuarantorParticipantIdentifier(), g.getGuarantorParticipantCode(), root),
                g.getBusinessCaseId(),
                g.getApplicationMessageInstanceId(),
                directory
            );
        }

        // 3. 当前有效质押当事人（出质人、质权人，优先于被保证人保留质权人角色）及已解除质押的历史质权人
        if (activePledge != null) {
            putDraftIfAbsent(
                drafts,
                "PLEDGOR",
                "PLEDGE",
                "NES.009 票据质押",
                resolveChannelCode(activePledge.getPledgorChannelCode(), activePledge.getPledgorParticipantCode(), directory),
                activePledge.getPledgorParticipantCode(),
                activePledge.getPledgorParticipantIdentifier(),
                fallbackBillPartyName(activePledge.getPledgorParticipantIdentifier(), activePledge.getPledgorParticipantCode(), root),
                activePledge.getBusinessCaseId(),
                activePledge.getApplicationMessageInstanceId(),
                directory
            );
            putDraftIfAbsent(
                drafts,
                "PLEDGEE",
                "PLEDGE",
                "NES.009 票据质押",
                resolveChannelCode(activePledge.getPledgeeChannelCode(), activePledge.getPledgeeParticipantCode(), directory),
                activePledge.getPledgeeParticipantCode(),
                activePledge.getPledgeeParticipantIdentifier(),
                fallbackBillPartyName(activePledge.getPledgeeParticipantIdentifier(), activePledge.getPledgeeParticipantCode(), root),
                activePledge.getBusinessCaseId(),
                activePledge.getApplicationMessageInstanceId(),
                directory
            );
        }
        for (GuaranteeRecord g : activeGuarantees) {
            putDraftIfAbsent(
                drafts,
                "GUARANTEED_PARTY",
                "GUARANTEE",
                "NES.004 被保证人",
                resolveChannelCode(g.getGuaranteedPartyChannelCode(), g.getGuaranteedPartyParticipantCode(), directory),
                g.getGuaranteedPartyParticipantCode(),
                g.getGuaranteedPartyParticipantIdentifier(),
                fallbackBillPartyName(g.getGuaranteedPartyParticipantIdentifier(), g.getGuaranteedPartyParticipantCode(), root),
                g.getBusinessCaseId(),
                g.getApplicationMessageInstanceId(),
                directory
            );
        }
        for (PledgeRecord rp : releasedPledges) {
            putDraftIfAbsent(
                drafts,
                "RELEASED_PLEDGEE",
                "PLEDGE_RELEASE",
                "NES.010 已解除质押",
                resolveChannelCode(rp.getPledgeeChannelCode(), rp.getPledgeeParticipantCode(), directory),
                rp.getPledgeeParticipantCode(),
                rp.getPledgeeParticipantIdentifier(),
                fallbackBillPartyName(rp.getPledgeeParticipantIdentifier(), rp.getPledgeeParticipantCode(), root),
                rp.getBusinessCaseId(),
                rp.getApplicationMessageInstanceId(),
                directory
            );
        }

        // 4. 血缘已签收背书链全员（按倒序由近及远补充，含背书人及后续流转给同业/贴现前的末手被背书人）
        for (int i = lineageEndorsements.size() - 1; i >= 0; i--) {
            EndorsementRecord e = lineageEndorsements.get(i);
            String seqSuffix = notBlank(e.getBehaviorSeq()) ? " #" + e.getBehaviorSeq().trim() : "";
            putDraftIfAbsent(
                drafts,
                "ENDORSER",
                "ENDORSEMENT",
                "NES.006 背书转让" + seqSuffix,
                resolveChannelCode(null, e.getEndorserParticipantCode(), directory),
                e.getEndorserParticipantCode(),
                e.getEndorserParticipantIdentifier(),
                fallbackBillPartyName(e.getEndorserParticipantIdentifier(), e.getEndorserParticipantCode(), root),
                e.getBusinessCaseId(),
                e.getApplicationMessageInstanceId(),
                directory
            );
            putDraftIfAbsent(
                drafts,
                "ENDORSEE_INTERMEDIATE",
                "ENDORSEMENT",
                "NES.006 历史被背书人" + seqSuffix,
                resolveChannelCode(e.getEndorseeChannelCode(), e.getEndorseeParticipantCode(), directory),
                e.getEndorseeParticipantCode(),
                e.getEndorseeParticipantIdentifier(),
                fallbackBillPartyName(e.getEndorseeParticipantIdentifier(), e.getEndorseeParticipantCode(), root),
                e.getBusinessCaseId(),
                e.getApplicationMessageInstanceId(),
                directory
            );
        }

        // 5. 融资贴现当事人（贴入行、贴出人、保证增信行、贴现保证人）
        if (latestDiscount != null) {
            putDraftIfAbsent(
                drafts,
                "DISCOUNT_INVESTOR",
                "DISCOUNT",
                "NES.007 票据贴现",
                resolveChannelCode(latestDiscount.getInvestorChannelCode(), latestDiscount.getInvestorParticipantCode(), directory),
                latestDiscount.getInvestorParticipantCode(),
                latestDiscount.getInvestorParticipantIdentifier(),
                null,
                latestDiscount.getBusinessCaseId(),
                latestDiscount.getApplicationMessageInstanceId(),
                directory
            );
            putDraftIfAbsent(
                drafts,
                "DISCOUNT_APPLICANT",
                "DISCOUNT",
                "NES.007 票据贴现",
                resolveChannelCode(latestDiscount.getApplicantChannelCode(), latestDiscount.getApplicantParticipantCode(), directory),
                latestDiscount.getApplicantParticipantCode(),
                latestDiscount.getApplicantParticipantIdentifier(),
                fallbackBillPartyName(latestDiscount.getApplicantParticipantIdentifier(), latestDiscount.getApplicantParticipantCode(), root),
                latestDiscount.getBusinessCaseId(),
                latestDiscount.getApplicationMessageInstanceId(),
                directory
            );
            if (notBlank(latestDiscount.getGuaranteeEnhancerParticipantCode())) {
                putDraftIfAbsent(
                    drafts,
                    "GUARANTEE_ENHANCER",
                    "DISCOUNT",
                    "NES.005 保证增信",
                    resolveChannelCode(latestDiscount.getGuaranteeEnhancerChannelCode(), latestDiscount.getGuaranteeEnhancerParticipantCode(), directory),
                    latestDiscount.getGuaranteeEnhancerParticipantCode(),
                    latestDiscount.getGuaranteeEnhancerParticipantIdentifier(),
                    null,
                    latestDiscount.getBusinessCaseId(),
                    latestDiscount.getApplicationMessageInstanceId(),
                    directory
                );
            }
            if (notBlank(latestDiscount.getDiscountGuarantorParticipantCode())) {
                putDraftIfAbsent(
                    drafts,
                    "DISCOUNT_GUARANTOR",
                    "DISCOUNT",
                    "NES.007 贴现保证",
                    resolveChannelCode(latestDiscount.getDiscountGuarantorChannelCode(), latestDiscount.getDiscountGuarantorParticipantCode(), directory),
                    latestDiscount.getDiscountGuarantorParticipantCode(),
                    latestDiscount.getDiscountGuarantorParticipantIdentifier(),
                    null,
                    latestDiscount.getBusinessCaseId(),
                    latestDiscount.getApplicationMessageInstanceId(),
                    directory
                );
            }
        }

        // 6. 贴现后同业交易与再贴现前手（按业务指南 §7.2 第7条纳入图谱并标明同业免追索规则）
        for (int i = billTradeDeals.size() - 1; i >= 0; i--) {
            Map<String, Object> deal = billTradeDeals.get(i);
            String busiType = defaultText(toText(rowValue(deal, "business_type")), "BT01");
            String dealLabel = "BT02".equals(busiType)
                ? "CES.004 质押式回购"
                : "BT03".equals(busiType) ? "CES.007 买断式回购" : "CES.001 转贴现交易";
            Long caseId = toLong(rowValue(deal, "business_case_id"));
            Long msgId = toLong(rowValue(deal, "notice_message_instance_id"));
            String seller = toText(rowValue(deal, "seller_branch"));
            String buyer = toText(rowValue(deal, "buyer_branch"));
            if (notBlank(seller)) {
                putDraftIfAbsent(
                    drafts,
                    "TRADE_COUNTERPARTY",
                    "TRADE",
                    dealLabel,
                    resolveChannelCode(null, seller, directory),
                    seller,
                    seller,
                    null,
                    caseId,
                    msgId,
                    directory
                );
            }
            if (notBlank(buyer)) {
                putDraftIfAbsent(
                    drafts,
                    "TRADE_COUNTERPARTY",
                    "TRADE",
                    dealLabel,
                    resolveChannelCode(null, buyer, directory),
                    buyer,
                    buyer,
                    null,
                    caseId,
                    msgId,
                    directory
                );
            }
        }
        for (int i = billRediscounts.size() - 1; i >= 0; i--) {
            Map<String, Object> rd = billRediscounts.get(i);
            String busiType = defaultText(toText(rowValue(rd, "business_type")), "RBT02");
            String rdLabel = "RBT01".equals(busiType) ? "CES.022 买断式再贴现" : "CES.020 质押式再贴现";
            Long caseId = toLong(rowValue(rd, "business_case_id"));
            Long msgId = toLong(rowValue(rd, "response_message_instance_id"));
            String rq = toText(rowValue(rd, "rq_branch"));
            String cp = toText(rowValue(rd, "cp_branch"));
            if (notBlank(rq)) {
                putDraftIfAbsent(
                    drafts,
                    "REDISCOUNT_COUNTERPARTY",
                    "REDISCOUNT",
                    rdLabel,
                    resolveChannelCode(null, rq, directory),
                    rq,
                    rq,
                    null,
                    caseId,
                    msgId,
                    directory
                );
            }
            if (notBlank(cp)) {
                putDraftIfAbsent(
                    drafts,
                    "REDISCOUNT_COUNTERPARTY",
                    "REDISCOUNT",
                    rdLabel,
                    resolveChannelCode(null, cp, directory),
                    cp,
                    cp,
                    null,
                    caseId,
                    msgId,
                    directory
                );
            }
        }

        // 7. 基本当事人（承兑人、出票人、首手收款人）
        putDraftIfAbsent(
            drafts,
            "ACCEPTOR",
            "BILL",
            "NES.002 承兑签收",
            resolveChannelCode(root.getAcceptorChannelCode(), root.getAcceptorParticipantCode(), directory),
            root.getAcceptorParticipantCode(),
            root.getAcceptorParticipantIdentifier(),
            firstNonBlank(anchor.getAcceptorName(), root.getAcceptorName()),
            null,
            null,
            directory
        );
        putDraftIfAbsent(
            drafts,
            "DRAWER",
            "BILL",
            "NES.001 出票登记",
            resolveChannelCode(root.getDrawerChannelCode(), root.getDrawerParticipantCode(), directory),
            root.getDrawerParticipantCode(),
            root.getDrawerParticipantIdentifier(),
            firstNonBlank(anchor.getDrawerName(), root.getDrawerName()),
            null,
            null,
            directory
        );
        putDraftIfAbsent(
            drafts,
            "PAYEE",
            "BILL",
            "NES.003 首手收款",
            resolveChannelCode(root.getPayeeChannelCode(), root.getPayeeParticipantCode(), directory),
            root.getPayeeParticipantCode(),
            root.getPayeeParticipantIdentifier(),
            firstNonBlank(anchor.getPayeeName(), root.getPayeeName()),
            null,
            null,
            directory
        );
    }

    /**
     * 将单个当事方按主体键去重写入盾牌草稿表。
     *
     * <p>实现要点：参与者代码和识别代码均为空时跳过；同主体已存在时保留首次写入的更高优先级角色。
     *
     * @param drafts 盾牌草稿映射表。
     * @param roleCode 业务角色代码。
     * @param sourceType 来源业务类型。
     * @param sourceLabel 来源业务中文说明。
     * @param channelCode 6 位办理渠道代码。
     * @param participantCode 9 位参与者代码。
     * @param identifier 主体识别代码或参与者代码。
     * @param fallbackName 票据主档兜底名称。
     * @param businessCaseId 关联业务案例主键。
     * @param messageInstanceId 关联报文实例主键。
     * @param directory 参与方名称索引目录。
     */
    private void putDraftIfAbsent(
        Map<String, ShieldDraft> drafts,
        String roleCode,
        String sourceType,
        String sourceLabel,
        String channelCode,
        String participantCode,
        String identifier,
        String fallbackName,
        Long businessCaseId,
        Long messageInstanceId,
        PartyDirectory directory
    ) {
        String pCode = clean(participantCode);
        String idVal = firstNonBlank(identifier, pCode);
        if (pCode == null && idVal == null) {
            return;
        }
        String dedupKey = partyKey(idVal, pCode);
        if (dedupKey == null || drafts.containsKey(dedupKey)) {
            return;
        }
        String resolvedChannel = resolveChannelCode(channelCode, pCode, directory);
        PartyProfile profile = resolvePartyProfile(resolvedChannel, pCode, idVal, fallbackName, directory);
        drafts.put(
            dedupKey,
            new ShieldDraft(
                roleCode,
                sourceType,
                sourceLabel,
                resolvedChannel,
                pCode != null ? pCode : idVal,
                idVal,
                profile,
                businessCaseId,
                messageInstanceId
            )
        );
    }

    /**
     * 解析当前持票人是否正处于回头持票状态，并返回对应的回头类型。
     *
     * <p>实现要点：多次循环回头（{@code MULTI_LOOP}）时取最后一笔命中记录的实际回头类型，
     * 从而精准区分当前持票人是出票人回头、承兑人回头还是一般前手回头。
     *
     * @param report 回头背书分析报告。
     * @return {@code DRAWER_RETURN} / {@code ACCEPTOR_RETURN} / {@code PRIOR_ENDORSER_RETURN}；未处于当前回头持票时返回 {@code null}。
     */
    private String resolveCurrentReturnType(BackEndorsementDetectionService.BackEndorsementReport report) {
        if (report == null || !report.backEndorsed || !report.currentlyBackEndorsed) {
            return null;
        }
        if (BackEndorsementDetectionService.TYPE_MULTI.equals(report.primaryType)
            && report.hits != null
            && !report.hits.isEmpty()) {
            Object lastType = report.hits.get(report.hits.size() - 1).get("type");
            if (lastType != null) {
                return String.valueOf(lastType);
            }
        }
        return report.primaryType;
    }

    /**
     * 依据《票据法》第 69 条判断指定盾牌主体是否受回头票追索限制。
     *
     * <p>实现要点：
     * 1. 出票人回头：不得向其前手（背书人、收款人、贴现参与方等）行使追索权（承兑人若异于出票人仍为主债务人）；
     * 2. 承兑人回头：债权债务混同，不得向任何前手行使追索权；
     * 3. 一般前手回头：不得向回头闭环中位于自身之后的后手背书人行使追索权。
     *
     * @param currentReturnType 当前持票人回头类型。
     * @param draft 候选盾牌草稿。
     * @param draftPartyKey 候选主体键。
     * @param acceptorPartyKey 承兑人主体键。
     * @param backLoopSubsequentKeys 闭环内位于当前持票人之后的后手主体键集合。
     * @return 受限法律文案；未触发回头票限制时返回 {@code null}。
     */
    private String evaluateBackEndorsementRestriction(
        String currentReturnType,
        ShieldDraft draft,
        String draftPartyKey,
        String acceptorPartyKey,
        Set<String> backLoopSubsequentKeys
    ) {
        if (currentReturnType == null) {
            return null;
        }
        if (BackEndorsementDetectionService.TYPE_ACCEPTOR.equals(currentReturnType)) {
            return "《票据法》第69条：承兑人回头持票至到期日债权债务混同，不得追索前手";
        }
        if (BackEndorsementDetectionService.TYPE_DRAWER.equals(currentReturnType)) {
            boolean isDistinctAcceptor = "ACCEPTOR".equals(draft.roleCode)
                && draftPartyKey != null
                && draftPartyKey.equals(acceptorPartyKey);
            if (!isDistinctAcceptor) {
                return "《票据法》第69条：出票人回头持票不得向其前手行使追索权";
            }
            return null;
        }
        if (BackEndorsementDetectionService.TYPE_PRIOR.equals(currentReturnType)
            && draftPartyKey != null
            && backLoopSubsequentKeys.contains(draftPartyKey)) {
            return "《票据法》第69条：回头闭环内后手不可追索";
        }
        return null;
    }

    /**
     * 收集背书链中出现在指定主体首次背书之后的全部后手主体键集合。
     *
     * <p>实现要点：沿正序背书链定位当前持票人最早作为背书人转出的下标，将其后的所有背书人与被背书人记为闭环内后手。
     *
     * @param lineageEndorsements 正序血缘背书链。
     * @param holderPartyKey 当前持票人主体键。
     * @return 位于当前持票人之后的后手主体键集合。
     */
    private Set<String> collectSubsequentPartyKeys(
        List<EndorsementRecord> lineageEndorsements,
        String holderPartyKey
    ) {
        Set<String> result = new HashSet<String>();
        if (holderPartyKey == null || lineageEndorsements.isEmpty()) {
            return result;
        }
        int firstOutIndex = -1;
        for (int i = 0; i < lineageEndorsements.size(); i++) {
            EndorsementRecord e = lineageEndorsements.get(i);
            String fromKey = partyKey(e.getEndorserParticipantIdentifier(), e.getEndorserParticipantCode());
            if (holderPartyKey.equals(fromKey)) {
                firstOutIndex = i;
                break;
            }
        }
        if (firstOutIndex < 0) {
            return result;
        }
        for (int i = firstOutIndex; i < lineageEndorsements.size(); i++) {
            EndorsementRecord e = lineageEndorsements.get(i);
            String fromKey = partyKey(e.getEndorserParticipantIdentifier(), e.getEndorserParticipantCode());
            String toKey = partyKey(e.getEndorseeParticipantIdentifier(), e.getEndorseeParticipantCode());
            if (fromKey != null && !holderPartyKey.equals(fromKey)) {
                result.add(fromKey);
            }
            if (toKey != null && !holderPartyKey.equals(toKey)) {
                result.add(toKey);
            }
        }
        return result;
    }

    /**
     * 判断当前持票人是否曾在血缘背书链中作为背书人出现（用于识别再追索或回头闭环场景）。
     *
     * <p>实现要点：比对每条已签收背书的背书人主体键与当前持票人主体键。
     *
     * @param lineageEndorsements 血缘已签收背书链。
     * @param holderPartyKey 当前持票人主体键。
     * @return 曾作为背书人出现返回 {@code true}，否则返回 {@code false}。
     */
    private boolean hasAppearedAsEndorser(
        List<EndorsementRecord> lineageEndorsements,
        String holderPartyKey
    ) {
        if (holderPartyKey == null) {
            return false;
        }
        for (EndorsementRecord e : lineageEndorsements) {
            if (holderPartyKey.equals(partyKey(e.getEndorserParticipantIdentifier(), e.getEndorserParticipantCode()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 收集与当前持票人同为同一票据债务人担保的其他共同保证人主体键集合。
     *
     * <p>实现要点：当当前持票人为某份保证的保证人时，同一被保证人名下的其余保证人均不得被其互相追索。
     *
     * @param guarantees 血缘有效保证列表。
     * @param holderParticipantCode 当前持票人参与者代码。
     * @param holderIdentifier 当前持票人主体识别代码。
     * @return 受限的共同保证人主体键集合。
     */
    private Set<String> collectCoGuarantorKeys(
        List<GuaranteeRecord> guarantees,
        String holderParticipantCode,
        String holderIdentifier
    ) {
        Set<String> result = new HashSet<String>();
        String holderKey = partyKey(holderIdentifier, holderParticipantCode);
        if (holderKey == null) {
            return result;
        }
        for (GuaranteeRecord g : guarantees) {
            String gKey = partyKey(g.getGuarantorParticipantIdentifier(), g.getGuarantorParticipantCode());
            if (!holderKey.equals(gKey)) {
                continue;
            }
            String debtorKey = partyKey(
                g.getGuaranteedPartyParticipantIdentifier(),
                g.getGuaranteedPartyParticipantCode()
            );
            for (GuaranteeRecord other : guarantees) {
                String otherDebtor = partyKey(
                    other.getGuaranteedPartyParticipantIdentifier(),
                    other.getGuaranteedPartyParticipantCode()
                );
                if (sameText(debtorKey, otherDebtor)) {
                    addPartyKeys(
                        result,
                        other.getGuarantorParticipantCode(),
                        other.getGuarantorParticipantIdentifier()
                    );
                }
            }
        }
        return result;
    }

    /**
     * 收集为承兑人提供有效保证的保证人主体键集合（供 OP01 有限追索判定使用）。
     *
     * <p>实现要点：筛选被保证人与承兑人一致的有效保证，提取其保证人主体键。
     *
     * @param guarantees 血缘有效保证列表。
     * @param acceptorIdentifier 承兑人主体识别代码。
     * @param acceptorParticipantCode 承兑人参与者代码。
     * @return 承兑人保证人主体键集合。
     */
    private Set<String> collectAcceptorGuarantorKeys(
        List<GuaranteeRecord> guarantees,
        String acceptorIdentifier,
        String acceptorParticipantCode
    ) {
        Set<String> result = new HashSet<String>();
        String accKey = partyKey(acceptorIdentifier, acceptorParticipantCode);
        if (accKey == null) {
            return result;
        }
        for (GuaranteeRecord g : guarantees) {
            String guaranteedKey = partyKey(
                g.getGuaranteedPartyParticipantIdentifier(),
                g.getGuaranteedPartyParticipantCode()
            );
            if (accKey.equals(guaranteedKey)) {
                addPartyKeys(result, g.getGuarantorParticipantCode(), g.getGuarantorParticipantIdentifier());
            }
        }
        return result;
    }

    /**
     * 为合法可追索绿盾生成清晰的业务与法条依据文案。
     *
     * <p>实现要点：按保证、质押、贴现后、背书前手、承兑人、出票人等角色给出面向联调人员的精准解释。
     *
     * @param draft 盾牌草稿。
     * @param limitedRecourse 是否为 OP01 有限追索票据。
     * @return 可直接追索依据说明。
     */
    private String buildEligibleReason(
        ShieldDraft draft,
        boolean limitedRecourse,
        RecourseStageInfo stageInfo
    ) {
        String role = draft.roleCode;
        boolean postDiscountOnline = stageInfo != null
            && ("POST_DISCOUNT_ONLINE".equals(stageInfo.stageCode)
                || "POST_DISCOUNT_PENETRATE".equals(stageInfo.stageCode)
                || "POST_DISCOUNT_GUARANTOR".equals(stageInfo.stageCode));
        if ("GUARANTEE_ENHANCER".equals(role)) {
            return "贴现后保证增信行（场景 1 第一顺位），发起追偿后由票交所自动清算（免应答）";
        }
        if ("DISCOUNT_INSTITUTION".equals(role) || "DISCOUNT_INVESTOR".equals(role)) {
            return "POST_DISCOUNT_GUARANTOR".equals(stageInfo == null ? null : stageInfo.stageCode)
                ? "保证增信行/贴现保证人依法向贴现行（贴入人）追偿，由票交所自动清算（免应答）"
                : "贴现贴入行（场景 1 核心线上追偿对象），发起追偿后由票交所自动清算（免应答）";
        }
        if ("DISCOUNT_GUARANTOR".equals(role)) {
            return "贴现保证人（场景 1 线上追偿连带责任方），贴现行追偿不足时由票交所自动清算（免应答）";
        }
        if ("DISCOUNT_APPLICANT".equals(role)) {
            return postDiscountOnline
                ? "贴现申请人（贴出人），线上追偿失败后可穿透追索的直接贴现前前手（场景 8）"
                : "贴现申请人（贴出人），贴现行（贴入人）的直接前手连带责任人（场景 4）";
        }
        if ("GUARANTOR".equals(role)) {
            return limitedRecourse
                ? "有限追索（OP01）下承兑人的连带保证人，承担连带清偿责任"
                : "有效票据保证人（含父代整包保证），与被保证人承担连带票据责任";
        }
        if ("GUARANTEED_PARTY".equals(role)) {
            return "持票人为保证人（场景 6），依法享有向被保证人及其各前手追偿的权利";
        }
        if ("PLEDGOR".equals(role)) {
            return "质权人行使追索权时（场景 7），出质人为直接前手责任人";
        }
        if ("ENDORSER".equals(role)) {
            return postDiscountOnline
                ? "贴现前流转背书前手，线上追偿失败后可依法穿透发起 NES.012 追索（场景 8）"
                : "已签收流转背书前手（含父代拆票前背书链），依法承担连带票据责任，支持跳跃追索";
        }
        if ("ACCEPTOR".equals(role)) {
            return limitedRecourse
                ? "有限追索（OP01）下主债务人（承兑人），承担最终付款责任"
                : "票据主债务人（承兑人），承担无条件到期付款与最终清偿责任";
        }
        if ("DRAWER".equals(role)) {
            return "票据签发人（出票人），承担保证承兑与保证付款的连带追索责任";
        }
        return "位于当前持票人合法追索责任顺位内，可发起 NES.012 追索通知";
    }

    /**
     * 为受限灰/红盾生成按 CPES 规范优先级排序的精确不可追索原因。
     *
     * <p>实现要点：按「OP01 有限追索 → 质权人/已解质押质权人 → 已赎回贴入人 → 同业转贴现/再贴现前手免责 →
     * 场景(2)/(3)保证增信行仅追贴现行 → 共同保证人禁互追 → 再追索后手 → 其余历史方」顺序判定。
     *
     * @param draft 盾牌草稿。
     * @param draftPartyKey 盾牌主体键。
     * @param limitedRecourse 是否为 OP01 有限追索票据。
     * @param acceptorPartyKey 承兑人主体键。
     * @param acceptorGuarantorKeys 承兑人保证人主体键集合。
     * @param pledgeeKeys 当前质权人主体键集合。
     * @param coGuarantorKeys 同债务人共同保证人主体键集合。
     * @param recourserWasPriorEndorser 当前持票人是否曾为历史背书人。
     * @param subsequentKeys 位于当前持票人之后的后手主体键集合。
     * @param latestDiscount 最新贴现记录。
     * @param stageInfo 当前追索阶段信息。
     * @return 精确的受限原因说明。
     */
    private String buildRestrictedReason(
        ShieldDraft draft,
        String draftPartyKey,
        boolean limitedRecourse,
        String acceptorPartyKey,
        Set<String> acceptorGuarantorKeys,
        Set<String> pledgeeKeys,
        Set<String> coGuarantorKeys,
        boolean recourserWasPriorEndorser,
        Set<String> subsequentKeys,
        DiscountRecord latestDiscount,
        RecourseStageInfo stageInfo
    ) {
        if (limitedRecourse
            && (draftPartyKey == null
                || (!draftPartyKey.equals(acceptorPartyKey)
                    && !acceptorGuarantorKeys.contains(draftPartyKey)))) {
            return "有限追索（OP01）：仅可向承兑人及其保证人追索";
        }
        if ("PLEDGEE".equals(draft.roleCode)
            || (draftPartyKey != null && pledgeeKeys.contains(draftPartyKey))) {
            return "《业务指南》§7.2 第6条：质权人受保护，不得作为被追索人";
        }
        if ("RELEASED_PLEDGEE".equals(draft.roleCode)) {
            return "《业务方案》§3.6.5：已解除质押的质权人不可被追索";
        }
        if (("DISCOUNT_INVESTOR".equals(draft.roleCode) || "DISCOUNT_INSTITUTION".equals(draft.roleCode))
            && latestDiscount != null
            && "REDEEMED".equals(latestDiscount.getBusinessStatus())) {
            return "《业务方案》§3.6.5：回购式贴现（已赎回）的原贴入人不可被追索";
        }
        if ("TRADE_COUNTERPARTY".equals(draft.roleCode)
            || "REDISCOUNT_COUNTERPARTY".equals(draft.roleCode)) {
            return "《业务指南》§7.2 第7条：贴现后同业转贴现/回购/再贴现前手不承担追索责任（仅可追偿保证增信行、贴入人、贴现保证人及贴入人前手）";
        }
        if (stageInfo != null && "POST_DISCOUNT_GUARANTOR".equals(stageInfo.stageCode)) {
            return "CPES 场景(2)/(3)：保证增信行/贴现保证人仅可向贴现机构参与者（贴入人）追偿";
        }
        if (draftPartyKey != null && coGuarantorKeys.contains(draftPartyKey)) {
            return "《业务指南》§7.2 第5条：同债务人共同保证人之间不得互相追索";
        }
        if (recourserWasPriorEndorser
            && draftPartyKey != null
            && subsequentKeys.contains(draftPartyKey)) {
            return "再追索规则：不得向自身之后的后手背书人追索";
        }
        if ("ENDORSEE_INTERMEDIATE".equals(draft.roleCode)) {
            return "历史被背书人（未作为后续背书签章人或贴现申请人记载，不在法定背书前手顺位内）";
        }
        return "不在当前持票人合法追索顺位内";
    }

    /**
     * 组装左侧当前持票人的角色摘要文案。
     *
     * <p>实现要点：结合出票人/承兑人/首手收款人/质权人及回头票状态给出直观定位说明。
     *
     * @param anchor 目标子票。
     * @param root 整包根票。
     * @param holderPartyKey 当前持票人主体键。
     * @param activePledge 当前有效质押。
     * @param backReport 回头背书分析报告。
     * @return 持票人角色描述文本。
     */
    private String buildHolderRoleSummary(
        BillRecord anchor,
        BillRecord root,
        String holderPartyKey,
        PledgeRecord activePledge,
        BackEndorsementDetectionService.BackEndorsementReport backReport
    ) {
        List<String> tags = new ArrayList<String>();
        if (holderPartyKey != null) {
            if (holderPartyKey.equals(partyKey(root.getDrawerParticipantIdentifier(), root.getDrawerParticipantCode()))) {
                tags.add("出票人");
            }
            if (holderPartyKey.equals(partyKey(root.getAcceptorParticipantIdentifier(), root.getAcceptorParticipantCode()))) {
                tags.add("承兑人");
            }
            if (holderPartyKey.equals(partyKey(root.getPayeeParticipantIdentifier(), root.getPayeeParticipantCode()))) {
                tags.add("首手收款人");
            }
            if (activePledge != null
                && holderPartyKey.equals(partyKey(
                    activePledge.getPledgeeParticipantIdentifier(),
                    activePledge.getPledgeeParticipantCode()
                ))) {
                tags.add("质权人");
            }
        }
        if (backReport != null && backReport.currentlyBackEndorsed) {
            tags.add("回头持票");
        } else if ("追索中".equals(anchor.getCirculationFlag())) {
            tags.add("追索发起方");
        }
        if (tags.isEmpty()) {
            return "当前持票人（背书受让方）";
        }
        StringBuilder sb = new StringBuilder("当前持票人（");
        for (int i = 0; i < tags.size(); i++) {
            if (i > 0) {
                sb.append(" / ");
            }
            sb.append(tags.get(i));
        }
        sb.append("）");
        return sb.toString();
    }

    /**
     * 组装底部展示用的历史与在途追索流水列表。
     *
     * <p>实现要点：补充追索人与被追索人中文名称，保留 {@code businessCaseId} 与 {@code applicationMessageInstanceId}
     * 供前端直连实景报文泳道追踪弹窗。
     *
     * @param billRecourses 关联追索记录列表。
     * @param directory 参与方名称目录。
     * @param root 整包根票。
     * @return 面向前端展示的追索流水列表。
     */
    private List<Map<String, Object>> buildRecourseHistory(
        List<RecourseRecord> billRecourses,
        PartyDirectory directory,
        BillRecord root
    ) {
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        for (RecourseRecord r : billRecourses) {
            if (r == null) {
                continue;
            }
            PartyProfile recourser = resolvePartyProfile(
                r.getRecourserChannelCode(),
                r.getRecourserParticipantCode(),
                r.getRecourserIdentifier(),
                fallbackBillPartyName(r.getRecourserIdentifier(), r.getRecourserParticipantCode(), root),
                directory
            );
            PartyProfile recoursee = resolvePartyProfile(
                r.getRecourseeChannelCode(),
                r.getRecourseeParticipantCode(),
                r.getRecourseeIdentifier(),
                fallbackBillPartyName(r.getRecourseeIdentifier(), r.getRecourseeParticipantCode(), root),
                directory
            );
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("recourseId", r.getId());
            row.put("businessCaseId", r.getBusinessCaseId());
            row.put("recourseType", r.getRecourseType());
            row.put("recourseAmount", r.getRecourseAmount());
            row.put("recourseStatus", r.getRecourseStatus());
            row.put("recourserName", recourser.name);
            row.put("recourseeName", recoursee.name);
            row.put("applicationMessageInstanceId", r.getApplicationMessageInstanceId());
            row.put("responseMessageInstanceId", r.getResponseMessageInstanceId());
            rows.add(row);
        }
        return rows;
    }

    /**
     * 加载企业客户、机构参与者与业务渠道名称索引（单次批量读取，避免循环 N+1）。
     *
     * <p>实现要点：兼容达梦大写列键与 PostgreSQL 小写列键，同时索引 {@code subject_identifier} 与 {@code soc_code}。
     *
     * @return 参与方显示名称与类型索引目录。
     */
    private PartyDirectory loadPartyDirectory() {
        PartyDirectory dir = new PartyDirectory();
        List<Map<String, Object>> enterprises = safeList(graphTraceMapper.findEnterpriseDisplayIndex());
        for (Map<String, Object> row : enterprises) {
            String name = toText(rowValue(row, "customer_name"));
            String sub = toText(rowValue(row, "subject_identifier"));
            String soc = toText(rowValue(row, "soc_code"));
            String channel = toText(rowValue(row, "business_channel_code"));
            if (sub != null) {
                dir.enterpriseByKey.put(sub, new EnterpriseEntry(name, sub, channel));
            }
            if (soc != null && !dir.enterpriseByKey.containsKey(soc)) {
                dir.enterpriseByKey.put(soc, new EnterpriseEntry(name, firstNonBlank(sub, soc), channel));
            }
        }
        List<Map<String, Object>> branches = safeList(graphTraceMapper.findBranchDisplayIndex());
        for (Map<String, Object> row : branches) {
            String code = toText(rowValue(row, "participant_code"));
            String shortName = toText(rowValue(row, "short_name_zh"));
            String fullName = toText(rowValue(row, "full_name_zh"));
            String channel = toText(rowValue(row, "business_channel_code"));
            if (code != null) {
                dir.branchByCode.put(code, new BranchEntry(firstNonBlank(fullName, shortName, code), firstNonBlank(shortName, fullName, code), channel));
            }
            if (channel != null && !dir.branchByChannel.containsKey(channel)) {
                dir.branchByChannel.put(channel, new BranchEntry(firstNonBlank(fullName, shortName, channel), firstNonBlank(shortName, fullName, channel), channel));
            }
        }
        return dir;
    }

    /**
     * 从参与方目录派生简单名称映射，供 {@link BackEndorsementDetectionService} 零额外查询复用。
     *
     * <p>实现要点：优先填入企业全称，再补齐机构参与者简称。
     *
     * @param dir 已加载的参与方目录。
     * @return 主体键到展示名称的扁平映射。
     */
    private Map<String, String> buildNameIndex(PartyDirectory dir) {
        Map<String, String> map = new HashMap<String, String>();
        for (Map.Entry<String, EnterpriseEntry> entry : dir.enterpriseByKey.entrySet()) {
            if (notBlank(entry.getValue().name)) {
                map.put(entry.getKey(), entry.getValue().name);
            }
        }
        for (Map.Entry<String, BranchEntry> entry : dir.branchByCode.entrySet()) {
            if (notBlank(entry.getValue().shortName)) {
                map.putIfAbsent(entry.getKey(), entry.getValue().shortName);
            }
        }
        return map;
    }

    /**
     * 解析单个当事方的名称、简称、主体类型以及用于 {@code POST /api/business-initiation} 的发起/接收账户标识。
     *
     * <p>实现要点：先查企业主数据（{@code ENTERPRISE}），未命中则查机构参与者（{@code BANK}），
     * 两者皆未命中时依据识别代码形态推断类型并做合理简称裁剪。
     *
     * @param channelCode 6 位渠道代码。
     * @param participantCode 9 位参与者代码。
     * @param identifier 主体识别代码。
     * @param fallbackName 票据主档携带的兜底名称。
     * @param dir 参与方目录。
     * @return 规范化参与方展示档案。
     */
    private PartyProfile resolvePartyProfile(
        String channelCode,
        String participantCode,
        String identifier,
        String fallbackName,
        PartyDirectory dir
    ) {
        EnterpriseEntry ent = identifier == null ? null : dir.enterpriseByKey.get(identifier);
        if (ent != null) {
            String fullName = firstNonBlank(ent.name, fallbackName, identifier);
            return new PartyProfile(
                fullName,
                shortenName(fullName),
                "ENTERPRISE",
                firstNonBlank(ent.subjectIdentifier, identifier, participantCode)
            );
        }
        BranchEntry branch = participantCode == null ? null : dir.branchByCode.get(participantCode);
        if (branch == null && identifier != null) {
            branch = dir.branchByCode.get(identifier);
        }
        boolean looksLikeBank = branch != null
            && (identifier == null || identifier.equals(participantCode) || identifier.matches("\\d{9}"));
        if (looksLikeBank) {
            String fullName = firstNonBlank(branch.fullName, fallbackName, participantCode);
            String shortName = firstNonBlank(branch.shortName, shortenName(fullName));
            return new PartyProfile(
                fullName,
                shortName,
                "BANK",
                firstNonBlank(participantCode, identifier)
            );
        }
        boolean isBankByCode = identifier != null && identifier.matches("\\d{9}");
        String fullName = firstNonBlank(fallbackName, identifier, participantCode, "未知主体");
        return new PartyProfile(
            fullName,
            shortenName(fullName),
            isBankByCode ? "BANK" : "ENTERPRISE",
            isBankByCode ? firstNonBlank(participantCode, identifier) : firstNonBlank(identifier, participantCode)
        );
    }

    /**
     * 补齐参与方的 6 位业务办理渠道代码。
     *
     * <p>实现要点：优先采用显式 6 位渠道代码，缺失时查机构目录或从 9 位参与者代码截取前 6 位。
     *
     * @param channelCode 显式渠道代码。
     * @param participantCode 9 位参与者代码。
     * @param dir 参与方目录。
     * @return 6 位渠道代码或原始兜底值。
     */
    private String resolveChannelCode(String channelCode, String participantCode, PartyDirectory dir) {
        String c = clean(channelCode);
        if (c != null && c.length() == 6) {
            return c;
        }
        if (notBlank(participantCode)) {
            BranchEntry entry = dir.branchByCode.get(participantCode.trim());
            if (entry != null && notBlank(entry.channelCode)) {
                return entry.channelCode;
            }
            String p = participantCode.trim();
            if (p.length() >= 6) {
                return p.substring(0, 6);
            }
        }
        return c;
    }

    /**
     * 当主数据目录未收录该主体时，尝试从根票的出票人/承兑人/收款人名称兜底解析中文名称。
     *
     * <p>实现要点：按主体键比对根票基本当事人字段，避免在精简单测或离线数据中退化为纯代码。
     *
     * @param identifier 主体识别代码。
     * @param participantCode 参与者代码。
     * @param root 整包根票记录。
     * @return 匹配到的中文名称，未命中返回 {@code null}。
     */
    private String fallbackBillPartyName(String identifier, String participantCode, BillRecord root) {
        if (root == null) {
            return null;
        }
        String key = partyKey(identifier, participantCode);
        if (key == null) {
            return null;
        }
        if (key.equals(partyKey(root.getDrawerParticipantIdentifier(), root.getDrawerParticipantCode()))) {
            return root.getDrawerName();
        }
        if (key.equals(partyKey(root.getAcceptorParticipantIdentifier(), root.getAcceptorParticipantCode()))) {
            return root.getAcceptorName();
        }
        if (key.equals(partyKey(root.getPayeeParticipantIdentifier(), root.getPayeeParticipantCode()))) {
            return root.getPayeeName();
        }
        return null;
    }

    /**
     * 在合法候选索引中查找指定盾牌对应的优先级记录。
     *
     * <p>实现要点：优先按精确 {@code participantCode|identifier} 匹配，次选按主体键匹配（兼容 6 位/9 位历史差异）。
     *
     * @param identity 规范化组合键。
     * @param partyKey 主体键。
     * @param byIdentity 精确键索引。
     * @param byPartyKey 主体键索引。
     * @return 匹配的候选顺位；未命中返回 {@code null}。
     */
    private CandidateOrder matchCandidateOrder(
        String identity,
        String partyKey,
        Map<String, CandidateOrder> byIdentity,
        Map<String, CandidateOrder> byPartyKey
    ) {
        CandidateOrder direct = byIdentity.get(identity);
        if (direct != null) {
            return direct;
        }
        return partyKey == null ? null : byPartyKey.get(partyKey);
    }

    /**
     * 判断两个主体是否指向同一参与方。
     *
     * <p>实现要点：同时比对组合身份键与主体识别键，避免银行 6/9 位码差异导致漏判自身。
     *
     * @param idA 主体 A 组合键。
     * @param pkA 主体 A 主体键。
     * @param idB 主体 B 组合键。
     * @param pkB 主体 B 主体键。
     * @return 同一主体返回 {@code true}。
     */
    private boolean sameParty(String idA, String pkA, String idB, String pkB) {
        return sameText(idA, idB) || (pkA != null && pkA.equals(pkB));
    }

    /**
     * 将参与方的参与者代码与识别代码对应的主体键加入目标集合。
     *
     * <p>实现要点：忽略空值，保证受限主体集合无脏键。
     *
     * @param target 目标集合。
     * @param participantCode 参与者代码。
     * @param identifier 主体识别代码。
     */
    private void addPartyKeys(Set<String> target, String participantCode, String identifier) {
        String pk = partyKey(identifier, participantCode);
        if (pk != null) {
            target.add(pk);
        }
    }

    /**
     * 将角色代码映射为页面盾牌徽标中文文案。
     *
     * <p>实现要点：覆盖基本当事人、保证、质押、背书及贴现后增信全量角色。
     *
     * @param roleCode 角色代码。
     * @return 中文角色标签。
     */
    private static String roleLabelFor(String roleCode) {
        if ("GUARANTOR".equals(roleCode)) return "保证人（连带增信）";
        if ("GUARANTEED_PARTY".equals(roleCode)) return "被保证人";
        if ("PLEDGOR".equals(roleCode)) return "出质人";
        if ("PLEDGEE".equals(roleCode)) return "质权人（受保护）";
        if ("RELEASED_PLEDGEE".equals(roleCode)) return "已解质押质权人";
        if ("ENDORSER".equals(roleCode)) return "前手背书人";
        if ("ENDORSEE_INTERMEDIATE".equals(roleCode)) return "历史被背书人";
        if ("DISCOUNT_INSTITUTION".equals(roleCode) || "DISCOUNT_INVESTOR".equals(roleCode)) return "贴现贴入行";
        if ("DISCOUNT_APPLICANT".equals(roleCode)) return "贴现贴出人";
        if ("GUARANTEE_ENHANCER".equals(roleCode)) return "保证增信行";
        if ("DISCOUNT_GUARANTOR".equals(roleCode)) return "贴现保证人";
        if ("TRADE_COUNTERPARTY".equals(roleCode)) return "同业转贴现/回购前手";
        if ("REDISCOUNT_COUNTERPARTY".equals(roleCode)) return "再贴现交易对手";
        if ("ACCEPTOR".equals(roleCode)) return "承兑人（主债务人）";
        if ("DRAWER".equals(roleCode)) return "出票人";
        if ("PAYEE".equals(roleCode)) return "首手收款人";
        return defaultText(roleCode, "相关当事方");
    }

    /**
     * 为每张责任盾牌生成所属流转阶段的短标签（贴现前/贴现环节/贴现后线上追偿/贴现后同业前手）。
     *
     * <p>实现要点：帮助联调人员在责任盾牌图上直观区分贴现前背书链、贴现线上追偿梯队与同业免追索前手。
     *
     * @param roleCode 盾牌角色代码。
     * @param onlineAutoClear 是否为免应答自动清算的线上追偿对象。
     * @return 阶段短标签文本。
     */
    private static String stageTagFor(String roleCode, boolean onlineAutoClear) {
        if (onlineAutoClear) return "贴现后·线上追偿";
        if ("DISCOUNT_APPLICANT".equals(roleCode)) return "贴现环节·直接前手";
        if ("DISCOUNT_INSTITUTION".equals(roleCode) || "DISCOUNT_INVESTOR".equals(roleCode)) return "贴现环节·贴入行";
        if ("GUARANTEE_ENHANCER".equals(roleCode) || "DISCOUNT_GUARANTOR".equals(roleCode)) return "贴现环节·增信";
        if ("TRADE_COUNTERPARTY".equals(roleCode) || "REDISCOUNT_COUNTERPARTY".equals(roleCode)) return "贴现后·同业免责";
        if ("GUARANTOR".equals(roleCode) || "GUARANTEED_PARTY".equals(roleCode)) return "贴现前·保证增信";
        if ("PLEDGOR".equals(roleCode) || "PLEDGEE".equals(roleCode) || "RELEASED_PLEDGEE".equals(roleCode)) return "质押关系";
        if ("ENDORSER".equals(roleCode) || "ENDORSEE_INTERMEDIATE".equals(roleCode)) return "贴现前·背书链";
        return "贴现前·基本当事人";
    }

    /**
     * 将数据库数值列安全转换为 {@link Long}。
     *
     * <p>实现要点：兼容达梦 {@code BigDecimal}、PostgreSQL {@code Long}/{@code Integer} 与字符串类型。
     *
     * @param value 数据库列值。
     * @return 转换后的长整型，无法转换时返回 {@code null}。
     */
    private static Long toLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number) return ((Number) value).longValue();
        try {
            return Long.valueOf(String.valueOf(value).trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /**
     * 将候选来源类型映射为报文来源说明文本。
     *
     * <p>实现要点：用于给 {@link RecourseResponsibilityService} 返回的候选方生成清晰的业务来源标签。
     *
     * @param sourceType 来源业务类型代码。
     * @param roleCode 当事方角色代码。
     * @return 中文业务来源标签。
     */
    private static String sourceLabelFor(String sourceType, String roleCode) {
        if ("GUARANTEE".equals(sourceType)) return "NES.004 票据保证";
        if ("PLEDGE".equals(sourceType)) return "NES.009 票据质押";
        if ("ENDORSEMENT".equals(sourceType)) return "NES.006 背书转让";
        if ("DISCOUNT".equals(sourceType)) return "NES.007 票据贴现";
        if ("ACCEPTOR".equals(roleCode)) return "NES.002 承兑签收";
        if ("DRAWER".equals(roleCode)) return "NES.001 出票登记";
        return "票据登记主档";
    }

    /**
     * 将长企业全称压缩为适合矢量盾牌卡片显示的简称。
     *
     * <p>实现要点：去除常见公司尾缀（股份有限公司、有限责任公司、有限公司），超长时保留前 10 字。
     *
     * @param fullName 企业或机构全称。
     * @return 适合矢量节点展示的简称。
     */
    private static String shortenName(String fullName) {
        if (!notBlank(fullName)) {
            return "-";
        }
        String trimmed = fullName.trim()
            .replace("股份有限公司", "")
            .replace("有限责任公司", "")
            .replace("有限公司", "");
        if (trimmed.isEmpty()) {
            trimmed = fullName.trim();
        }
        return trimmed.length() > 12 ? trimmed.substring(0, 12) + "…" : trimmed;
    }

    /**
     * 格式化 25 位标准子票区间字符串（12 位起止序号逗号拼接）。
     *
     * <p>实现要点：不可分包票据或空区间返回 {@code "0"}，与票据主档与 CPES 规范一致。
     *
     * @param start 起始序号。
     * @param end 截止序号。
     * @return 规范化子票区间字符串。
     */
    private static String formatSubrange(Long start, Long end) {
        if (start == null || end == null || (start == 0L && end == 0L)) {
            return "0";
        }
        return String.format("%012d,%012d", start, end);
    }

    /**
     * 格式化易读千分位子票区间简写（如 {@code 80,001 ~ 90,000}）。
     *
     * <p>实现要点：空区间或 0 区间返回 {@code "整包"}。
     *
     * @param start 起始序号。
     * @param end 截止序号。
     * @return 面向界面展示的简短区间文本。
     */
    private static String formatRangeShort(Long start, Long end) {
        if (start == null || end == null || (start == 0L && end == 0L)) {
            return "整包";
        }
        return String.format(Locale.US, "%,d ~ %,d", start, end);
    }

    /**
     * 构造与 {@link RecourseResponsibilityService} 一致的参与者组合身份键。
     *
     * <p>实现要点：使用 {@code participantCode|identifier} 拼接，空值安全转字符串。
     *
     * @param participantCode 参与者代码。
     * @param identifier 主体识别代码。
     * @return 组合身份键。
     */
    private static String normalizeIdentity(String participantCode, String identifier) {
        return String.valueOf(clean(participantCode)) + "|" + String.valueOf(clean(identifier));
    }

    /**
     * 生成主体去重主键（优先使用主体识别代码，缺失时回退参与者代码）。
     *
     * <p>实现要点：保持与 {@link BackEndorsementDetectionService} 完全一致的主体键口径。
     *
     * @param identifier 主体识别代码。
     * @param participantCode 参与者代码。
     * @return 非空主体键，均为空白时返回 {@code null}。
     */
    private static String partyKey(String identifier, String participantCode) {
        return firstNonBlank(identifier, participantCode);
    }

    /**
     * 兼容大小写列名读取数据库 Map 行的字段值。
     *
     * <p>实现要点：依次尝试原键、大写键（达梦模式）和小写键（PostgreSQL 模式）。
     *
     * @param row 查询结果行。
     * @param key 列名。
     * @return 对应列值；不存在时返回 {@code null}。
     */
    private static Object rowValue(Map<String, Object> row, String key) {
        if (row == null || key == null) {
            return null;
        }
        if (row.containsKey(key)) {
            return row.get(key);
        }
        String upper = key.toUpperCase(Locale.ROOT);
        if (row.containsKey(upper)) {
            return row.get(upper);
        }
        return row.get(key.toLowerCase(Locale.ROOT));
    }

    /**
     * 将任意数据库列值转换为去首尾空白的字符串。
     *
     * <p>实现要点：空对象或全空白文本统一返回 {@code null}。
     *
     * @param value 原始列值。
     * @return 规范化文本或 {@code null}。
     */
    private static String toText(Object value) {
        return value == null ? null : clean(String.valueOf(value));
    }

    /**
     * 裁剪字符串首尾空白，空串统一归一化为 {@code null}。
     *
     * <p>实现要点：屏蔽达梦 Oracle 模式与 PostgreSQL 空串/NULL 差异。
     *
     * @param value 原始字符串。
     * @return 非空裁剪文本或 {@code null}。
     */
    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * 判断字符串是否包含非空白字符。
     *
     * <p>实现要点：复用 {@link #clean(String)} 统一判空。
     *
     * @param value 待检查文本。
     * @return 非空白返回 {@code true}。
     */
    private static boolean notBlank(String value) {
        return clean(value) != null;
    }

    /**
     * 返回可变参数中第一个非空白字符串。
     *
     * <p>实现要点：按传入优先级依次检查，全部为空时返回 {@code null}。
     *
     * @param values 候选字符串数组。
     * @return 首个非空白字符串或 {@code null}。
     */
    private static String firstNonBlank(String... values) {
        for (String v : values) {
            String c = clean(v);
            if (c != null) {
                return c;
            }
        }
        return null;
    }

    /**
     * 当输入为空白时回退默认值。
     *
     * <p>实现要点：纯空值兜底辅助。
     *
     * @param value 原始值。
     * @param fallback 默认值。
     * @return 非空文本或默认值。
     */
    private static String defaultText(String value, String fallback) {
        String c = clean(value);
        return c == null ? fallback : c;
    }

    /**
     * 判断两个可空字符串是否相等。
     *
     * <p>实现要点：双方同时为 {@code null} 时视为相等。
     *
     * @param left 左值。
     * @param right 右值。
     * @return 相等返回 {@code true}。
     */
    private static boolean sameText(String left, String right) {
        return left == null ? right == null : left.equals(right);
    }

    /**
     * 判断整数标记位是否为 {@code 1}。
     *
     * <p>实现要点：兼容空值，空值按 {@code false} 处理。
     *
     * @param flag 标志位。
     * @return 等于 1 时返回 {@code true}。
     */
    private static boolean isOne(Integer flag) {
        return flag != null && flag == 1;
    }

    /**
     * 安全比较两个可空长整型主键。
     *
     * <p>实现要点：空值按 {@code 0L} 参与比较。
     *
     * @param a 左值。
     * @param b 右值。
     * @return 标准比较符号。
     */
    private static int compareLong(Long a, Long b) {
        return Long.compare(a == null ? 0L : a, b == null ? 0L : b);
    }

    /**
     * 将可空列表转换为非空只读集合。
     *
     * <p>实现要点：防止 Mapper 返回 {@code null} 引发空指针。
     *
     * @param list 原始列表。
     * @param <T> 元素类型。
     * @return 原列表或空列表。
     */
    private static <T> List<T> safeList(List<T> list) {
        return list == null ? Collections.<T>emptyList() : list;
    }

    /**
     * CPES 贴现前/贴现后追索阶段判定值对象。
     *
     * <p><b>职责契约：</b>封装当前票据所处的法定追索场景分类及对应业务规则说明。
     * <p><b>结构说明：</b>包含 {@code stageCode}、{@code stageLabel} 与 {@code stageNotice} 三个只读字段。
     * <p><b>关键不变量：</b>阶段编码与 CPES 非交易分册 §2.12 及业务指南 §7.2 保持一致。
     */
    private static final class RecourseStageInfo {
        final String stageCode;
        final String stageLabel;
        final String stageNotice;

        /**
         * 构造追索阶段信息对象。
         *
         * <p>实现要点：保存不可变字段值。
         *
         * @param stageCode 阶段代码。
         * @param stageLabel 阶段中文名。
         * @param stageNotice 阶段规则摘要说明。
         */
        RecourseStageInfo(String stageCode, String stageLabel, String stageNotice) {
            this.stageCode = stageCode;
            this.stageLabel = stageLabel;
            this.stageNotice = stageNotice;
        }
    }

    /**
     * 工作模式判定结果值对象。
     *
     * <p><b>职责契约：</b>封装单张票据当前所处的追索地图模式、是否允许直接发起以及提示文案。
     * <p><b>结构说明：</b>包含 {@code mode}、{@code modeLabel}、{@code canInitiateNow}、
     * {@code recommendedCategory} 与 {@code eligibilityReason} 五个只读字段。
     * <p><b>关键不变量：</b>仅 {@code ELIGIBLE_RECOURSE} 模式下 {@code canInitiateNow} 允许为 {@code true}。
     */
    private static final class ModeDecision {
        final String mode;
        final String modeLabel;
        final boolean canInitiateNow;
        final String recommendedCategory;
        final String eligibilityReason;

        /**
         * 构造模式判定结果对象。
         *
         * <p>实现要点：直接保存不可变字段值。
         *
         * @param mode 模式编码。
         * @param modeLabel 模式中文名。
         * @param canInitiateNow 是否允许立即发起追索。
         * @param recommendedCategory 推荐追索业务种类（BC14/BC15）。
         * @param eligibilityReason 界面展示的判定说明。
         */
        ModeDecision(
            String mode,
            String modeLabel,
            boolean canInitiateNow,
            String recommendedCategory,
            String eligibilityReason
        ) {
            this.mode = mode;
            this.modeLabel = modeLabel;
            this.canInitiateNow = canInitiateNow;
            this.recommendedCategory = recommendedCategory;
            this.eligibilityReason = eligibilityReason;
        }
    }

    /**
     * 权威合法候选及其顺位包装对象。
     *
     * <p><b>职责契约：</b>保存 {@link RecourseResponsibilityService} 返回的候选人及其 1 基优先级。
     * <p><b>结构说明：</b>包含 {@code priority} 与 {@code candidate} 两个只读字段。
     * <p><b>关键不变量：</b>{@code priority} 严格按候选链顺序从 1 递增。
     */
    private static final class CandidateOrder {
        final int priority;
        final RecourseCandidate candidate;

        /**
         * 构造候选顺位包装对象。
         *
         * <p>实现要点：保存顺位序号与候选对象引用。
         *
         * @param priority 1 基责任顺位。
         * @param candidate 追索候选记录。
         */
        CandidateOrder(int priority, RecourseCandidate candidate) {
            this.priority = priority;
            this.candidate = candidate;
        }
    }

    /**
     * 单个当事方盾牌草稿模型（在最终叠态排序前承载基础属性）。
     *
     * <p><b>职责契约：</b>暂存去重后的当事方角色、来源、渠道/参与者标识及展示档案。
     * <p><b>结构说明：</b>包含角色、来源、代码、档案及关联业务案例/报文主键。
     * <p><b>关键不变量：</b>同一主体在同一张责任地图中仅保留一条草稿。
     */
    private static final class ShieldDraft {
        final String roleCode;
        final String sourceType;
        final String sourceLabel;
        final String channelCode;
        final String participantCode;
        final String identifier;
        final PartyProfile profile;
        final Long businessCaseId;
        final Long messageInstanceId;

        /**
         * 构造盾牌草稿对象。
         *
         * <p>实现要点：直接保存不可变字段。
         *
         * @param roleCode 业务角色代码。
         * @param sourceType 来源业务类型。
         * @param sourceLabel 来源业务说明。
         * @param channelCode 6 位渠道代码。
         * @param participantCode 9 位参与者代码。
         * @param identifier 主体识别代码。
         * @param profile 展示档案。
         * @param businessCaseId 业务案例主键。
         * @param messageInstanceId 报文实例主键。
         */
        ShieldDraft(
            String roleCode,
            String sourceType,
            String sourceLabel,
            String channelCode,
            String participantCode,
            String identifier,
            PartyProfile profile,
            Long businessCaseId,
            Long messageInstanceId
        ) {
            this.roleCode = roleCode;
            this.sourceType = sourceType;
            this.sourceLabel = sourceLabel;
            this.channelCode = channelCode;
            this.participantCode = participantCode;
            this.identifier = identifier;
            this.profile = profile;
            this.businessCaseId = businessCaseId;
            this.messageInstanceId = messageInstanceId;
        }
    }

    /**
     * 参与方展示名称与发起标识档案。
     *
     * <p><b>职责契约：</b>统一封装参与方全称、矢量图简称、主体类型及业务发起账户编码。
     * <p><b>结构说明：</b>包含 {@code name}、{@code shortName}、{@code partyType} 与 {@code initiationParticipantCode}。
     * <p><b>关键不变量：</b>{@code partyType} 恒取 {@code ENTERPRISE} 或 {@code BANK}。
     */
    private static final class PartyProfile {
        final String name;
        final String shortName;
        final String partyType;
        final String initiationParticipantCode;

        /**
         * 构造参与方展示档案。
         *
         * <p>实现要点：直接保存不可变属性。
         *
         * @param name 参与方全称。
         * @param shortName 参与方简称。
         * @param partyType 主体类型（ENTERPRISE/BANK）。
         * @param initiationParticipantCode 适配业务发起接口的账户编码。
         */
        PartyProfile(String name, String shortName, String partyType, String initiationParticipantCode) {
            this.name = name;
            this.shortName = shortName;
            this.partyType = partyType;
            this.initiationParticipantCode = initiationParticipantCode;
        }
    }

    /**
     * 参与方主数据内存索引目录。
     *
     * <p><b>职责契约：</b>在单次请求内缓存企业与机构参与者索引，避免逐条回表。
     * <p><b>结构说明：</b>包含企业主体索引 {@code enterpriseByKey}、机构参与者索引 {@code branchByCode}
     * 与渠道回退索引 {@code branchByChannel}。
     * <p><b>关键不变量：</b>仅在单次 {@link #buildForBill(Long)} 调用栈内生命周期有效，不跨请求缓存脏数据。
     */
    private static final class PartyDirectory {
        final Map<String, EnterpriseEntry> enterpriseByKey = new HashMap<String, EnterpriseEntry>();
        final Map<String, BranchEntry> branchByCode = new HashMap<String, BranchEntry>();
        final Map<String, BranchEntry> branchByChannel = new HashMap<String, BranchEntry>();
    }

    /**
     * 企业主数据轻量条目。
     *
     * <p><b>职责契约：</b>保存企业中文名称、主体识别码（票据账号）及所属渠道。
     * <p><b>结构说明：</b>包含 {@code name}、{@code subjectIdentifier} 与 {@code channelCode}。
     * <p><b>关键不变量：</b>只读值对象，不承载可变状态。
     */
    private static final class EnterpriseEntry {
        final String name;
        final String subjectIdentifier;
        final String channelCode;

        /**
         * 构造企业主数据轻量条目。
         *
         * <p>实现要点：保存不可变字段值。
         *
         * @param name 企业名称。
         * @param subjectIdentifier 企业主体识别码。
         * @param channelCode 办理渠道代码。
         */
        EnterpriseEntry(String name, String subjectIdentifier, String channelCode) {
            this.name = name;
            this.subjectIdentifier = subjectIdentifier;
            this.channelCode = channelCode;
        }
    }

    /**
     * 机构参与者主数据轻量条目。
     *
     * <p><b>职责契约：</b>保存机构参与者全称、简称及所属办理渠道。
     * <p><b>结构说明：</b>包含 {@code fullName}、{@code shortName} 与 {@code channelCode}。
     * <p><b>关键不变量：</b>只读值对象，不承载可变状态。
     */
    private static final class BranchEntry {
        final String fullName;
        final String shortName;
        final String channelCode;

        /**
         * 构造机构参与者轻量条目。
         *
         * <p>实现要点：保存不可变字段值。
         *
         * @param fullName 机构全称。
         * @param shortName 机构简称。
         * @param channelCode 办理渠道代码。
         */
        BranchEntry(String fullName, String shortName, String channelCode) {
            this.fullName = fullName;
            this.shortName = shortName;
            this.channelCode = channelCode;
        }
    }
}
