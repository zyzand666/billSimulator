package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillPartyRoleRecord;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.DiscountRecord;
import com.finance.billsim.domain.EndorsementRecord;
import com.finance.billsim.domain.GuaranteeRecord;
import com.finance.billsim.domain.PledgeRecord;
import com.finance.billsim.domain.RecourseCandidate;
import com.finance.billsim.domain.RecourseRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.GraphTraceMapper;
import com.finance.billsim.persistence.mapper.RecourseHistoryMapper;
import com.finance.billsim.protocol.ParticipantReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 按保证、质押、背书和基本当事人解析追索责任顺序。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `historyMapper`、`properties`、`tradeSupportService`、`addPostDiscountCandidates`、`addPostDiscountCandidate`、`failedCandidateKeys`、`discountCandidate`、`matches`、`addCandidate`；主要入口包括 `RecourseResponsibilityService`、`resolve`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class RecourseResponsibilityService {
    private final RecourseHistoryMapper historyMapper;
    private final SimulatorProperties properties;
    private final TradeSupportService tradeSupportService;
    private final BusinessMapper businessMapper;
    private final GraphTraceMapper graphTraceMapper;

    /**
     * 构造 `RecourseResponsibilityService` 并保存运行期协作者（兼容无动态主体解析器的单元测试构造）。
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param historyMapper 历史持久化接口，用于读取或写入相关表。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“RecourseResponsibilityService”处理的输入。
     */
    public RecourseResponsibilityService(
        RecourseHistoryMapper historyMapper,
        SimulatorProperties properties
    ) {
        this(historyMapper, properties, null, null, null);
    }

    /**
     * 构造 `RecourseResponsibilityService` 并保存运行期协作者，支持静态配置及动态报备渠道参与者解析。
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param historyMapper 历史持久化接口，用于读取或写入相关表。
     * @param properties 模拟器静态参与者配置。
     * @param tradeSupportService 动态渠道与参与者代码解析协作者。
     */
    public RecourseResponsibilityService(
        RecourseHistoryMapper historyMapper,
        SimulatorProperties properties,
        TradeSupportService tradeSupportService
    ) {
        this(historyMapper, properties, tradeSupportService, null, null);
    }

    /**
     * 构造支持全血缘拆票继承（背书链、保证人、贴现记录）与动态渠道解析的追索责任顺序服务。
     *
     * <p>实现要点：保存运行期只读查询协作者，拆包产生的子票可沿 {@code parent_bill_id} 完整继承父包签发前的有效背书、保证与贴现关系。
     *
     * @param historyMapper 单票保证、质押、背书、贴现及追索历史持久化接口。
     * @param properties 模拟器静态参与者配置。
     * @param tradeSupportService 动态渠道与参与者代码解析协作者。
     * @param businessMapper 票据包血缘查询接口，用于回溯父票主档。
     * @param graphTraceMapper 票包全量背书、保证、质押与贴现只读聚合查询接口。
     */
    @Autowired
    public RecourseResponsibilityService(
        RecourseHistoryMapper historyMapper,
        SimulatorProperties properties,
        TradeSupportService tradeSupportService,
        BusinessMapper businessMapper,
        GraphTraceMapper graphTraceMapper
    ) {
        this.historyMapper = historyMapper;
        this.properties = properties;
        this.tradeSupportService = tradeSupportService;
        this.businessMapper = businessMapper;
        this.graphTraceMapper = graphTraceMapper;
    }

    /**
     * 解析追索候选责任链。顺序考虑保证、质押、已签收背书、承兑人和出票人，排除追索人自身、质权人以及其他同一票据债务保证人；显式 RecorInf 只能从合法候选中选择。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常；读取处理所需的票据、报文、业务案例或交易关系。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param bill 票据对象，类型为 `BillRecord`，作为“resolve”处理的输入。
     * @param recourserParticipantCode recourser相关直接参与者代码。
     * @param recourserIdentifier recourser相关主体识别代码。
     * @param explicitRecoursee explicitrecoursee对象，类型为 `ParticipantReference`，作为“resolve”处理的输入。
     *
     * @return 返回本次选中的被追索人以及按优先顺序排列的完整候选链。
     */
    public Resolution resolve(
        BillRecord bill,
        String recourserParticipantCode,
        String recourserIdentifier,
        ParticipantReference explicitRecoursee
    ) {
        // 责任解析只读取已生效业务关系；等分化拆包产生的子票需沿 parent_bill_id 继承父包拆分前的有效保证、背书与贴现关系。
        List<BillRecord> lineage = loadBillLineage(bill);
        DiscountRecord discount = resolveLatestDiscount(bill, lineage);
        List<GuaranteeRecord> guarantees = resolveActiveGuarantees(bill, lineage);
        PledgeRecord pledge = resolveActivePledge(bill, lineage);
        List<EndorsementRecord> endorsements = resolveAcceptedEndorsements(bill, lineage, discount);
        List<RecourseRecord> priorRecourses =
            historyMapper.findRecoursesForApplicant(
                bill.getId(),
                recourserParticipantCode
            );

        String normalizedRecourserCode = normalizeParticipantCode(recourserParticipantCode);
        String recourserKey = identity(normalizedRecourserCode, recourserIdentifier);
        Set<String> pledgees = new HashSet<String>();
        if (pledge != null && pledge.getPledgeeParticipantCode() != null) {
            pledgees.add(identity(
                normalizeParticipantCode(pledge.getPledgeeParticipantCode()),
                pledge.getPledgeeParticipantIdentifier()
            ));
        }

        // 同一债务人名下的多个保证人之间不得互相追索（按参与者代码 + 主体识别代码精确匹配，避免同渠道银行与企业误判）。
        Set<String> prohibitedGuarantors = new HashSet<String>();
        for (GuaranteeRecord guarantee : guarantees) {
            if (samePartyIdentity(
                recourserKey,
                guarantee.getGuarantorParticipantCode(),
                guarantee.getGuarantorParticipantIdentifier()
            )) {
                for (GuaranteeRecord other : guarantees) {
                    if (sameText(
                            normalizeParticipantCode(guarantee.getGuaranteedPartyParticipantCode()),
                            normalizeParticipantCode(other.getGuaranteedPartyParticipantCode())
                        )
                        && sameText(
                            guarantee.getGuaranteedPartyParticipantIdentifier(),
                            other.getGuaranteedPartyParticipantIdentifier()
                        )) {
                        prohibitedGuarantors.add(identity(
                            normalizeParticipantCode(other.getGuarantorParticipantCode()),
                            other.getGuarantorParticipantIdentifier()
                        ));
                    }
                }
            }
        }

        // 有限追索票据只允许向承兑人及其保证人追索。
        boolean limitedRecourse = "OP01".equals(bill.getRecourseScope());
        List<GuaranteeRecord> eligibleGuarantees = new ArrayList<GuaranteeRecord>();
        for (GuaranteeRecord guarantee : guarantees) {
            if (!limitedRecourse
                || sameText(
                    guarantee.getGuaranteedPartyParticipantIdentifier(),
                    bill.getAcceptorParticipantIdentifier()
                )) {
                eligibleGuarantees.add(guarantee);
            }
        }
        guarantees = eligibleGuarantees;

        // LinkedHashMap 保留业务优先级，后续责任链按插入顺序落库。
        Map<String, RecourseCandidate> candidates =
            new LinkedHashMap<String, RecourseCandidate>();
        boolean postDiscountExclusive = false;
        if (!limitedRecourse) {
            postDiscountExclusive = addPostDiscountCandidates(
                candidates,
                discount,
                bill,
                recourserKey,
                priorRecourses,
                pledgees,
                prohibitedGuarantors
            );
        }
        if (!postDiscountExclusive) {
            for (GuaranteeRecord guarantee : guarantees) {
                if (samePartyIdentity(
                    recourserKey,
                    guarantee.getGuarantorParticipantCode(),
                    guarantee.getGuarantorParticipantIdentifier()
                )) {
                    addCandidate(
                        candidates,
                        new RecourseCandidate(
                            "GUARANTEED_PARTY",
                            guarantee.getGuaranteedPartyChannelCode(),
                            normalizeParticipantCode(guarantee.getGuaranteedPartyParticipantCode()),
                            guarantee.getGuaranteedPartyParticipantIdentifier(),
                            "GUARANTEE",
                            guarantee.getId()
                        ),
                        recourserKey,
                        pledgees,
                        prohibitedGuarantors
                    );
                } else {
                    addCandidate(
                        candidates,
                        new RecourseCandidate(
                            "GUARANTOR",
                            guarantee.getGuarantorChannelCode(),
                            normalizeParticipantCode(guarantee.getGuarantorParticipantCode()),
                            guarantee.getGuarantorParticipantIdentifier(),
                            "GUARANTEE",
                            guarantee.getId()
                        ),
                        recourserKey,
                        pledgees,
                        prohibitedGuarantors
                    );
                }
            }

            // 质权人是受保护主体，不能被选择为被追索人；质权人本人则从出质人开始追索。
            if (!limitedRecourse && pledge != null && samePartyIdentity(
                recourserKey,
                pledge.getPledgeeParticipantCode(),
                pledge.getPledgeeParticipantIdentifier()
            )) {
                addCandidate(
                    candidates,
                    new RecourseCandidate(
                        "PLEDGOR",
                        pledge.getPledgorChannelCode(),
                        normalizeParticipantCode(pledge.getPledgorParticipantCode()),
                        pledge.getPledgorParticipantIdentifier(),
                        "PLEDGE",
                        pledge.getId()
                    ),
                    recourserKey,
                    pledgees,
                    prohibitedGuarantors
                );
            }

            // 背书记录按时间倒序返回，越靠近当前持票人的前手优先级越高。
            // 若当前追索人曾在历史背书中作为背书人出现（再追索或回头票场景），必须排除其最早一次背书之后的全部后手背书人。
            if (!limitedRecourse) {
                int earliestRecourserIdx = -1;
                for (int i = 0; i < endorsements.size(); i++) {
                    EndorsementRecord endorsement = endorsements.get(i);
                    String normalizedEndorserCode =
                        normalizeParticipantCode(endorsement.getEndorserParticipantCode());
                    if (recourserKey.equals(identity(
                        normalizedEndorserCode,
                        endorsement.getEndorserParticipantIdentifier()
                    ))) {
                        // endorsements 按时间倒序排列，靠后的下标代表更早发生的背书。
                        earliestRecourserIdx = i;
                    }
                }
                int startIndex = earliestRecourserIdx >= 0 ? earliestRecourserIdx + 1 : 0;
                for (int i = startIndex; i < endorsements.size(); i++) {
                    EndorsementRecord endorsement = endorsements.get(i);
                    String normalizedEndorserCode =
                        normalizeParticipantCode(endorsement.getEndorserParticipantCode());
                    addCandidate(
                        candidates,
                        new RecourseCandidate(
                            "ENDORSER",
                            channelFor(normalizedEndorserCode),
                            normalizedEndorserCode,
                            endorsement.getEndorserParticipantIdentifier(),
                            "ENDORSEMENT",
                            endorsement.getId()
                        ),
                        recourserKey,
                        pledgees,
                        prohibitedGuarantors
                    );
                }
            }

            List<BillPartyRoleRecord> billRoles =
                historyMapper.findBillPartyRoles(bill.getId());
            for (BillPartyRoleRecord role : billRoles) {
                if ("ACCEPTOR".equals(role.getPartyRole())) {
                    addCandidate(
                        candidates,
                        new RecourseCandidate(
                            role.getPartyRole(),
                            role.getBusinessChannelCode(),
                            normalizeParticipantCode(role.getParticipantCode()),
                            role.getSubjectIdentifier(),
                            "BILL_PARTY",
                            role.getId()
                        ),
                        recourserKey,
                        pledgees,
                        prohibitedGuarantors
                    );
                }
            }
            if (!limitedRecourse) {
                for (BillPartyRoleRecord role : billRoles) {
                    if ("DRAWER".equals(role.getPartyRole())) {
                        addCandidate(
                            candidates,
                            new RecourseCandidate(
                                role.getPartyRole(),
                                role.getBusinessChannelCode(),
                                normalizeParticipantCode(role.getParticipantCode()),
                                role.getSubjectIdentifier(),
                                "BILL_PARTY",
                                role.getId()
                            ),
                            recourserKey,
                            pledgees,
                            prohibitedGuarantors
                        );
                    }
                }
            }
            addCandidate(
                candidates,
                new RecourseCandidate(
                    "ACCEPTOR",
                    bill.getAcceptorChannelCode(),
                    normalizeParticipantCode(bill.getAcceptorParticipantCode()),
                    bill.getAcceptorParticipantIdentifier(),
                    "BILL",
                    bill.getId()
                ),
                recourserKey,
                pledgees,
                prohibitedGuarantors
            );
            if (!limitedRecourse) {
                addCandidate(
                    candidates,
                    new RecourseCandidate(
                        "DRAWER",
                        bill.getDrawerChannelCode(),
                        normalizeParticipantCode(bill.getDrawerParticipantCode()),
                        bill.getDrawerParticipantIdentifier(),
                        "BILL",
                        bill.getId()
                    ),
                    recourserKey,
                    pledgees,
                    prohibitedGuarantors
                );
            }
        }

        // 显式 RecorInf 只能从合法候选链中选择，不能绕过业务资格校验。
        List<RecourseCandidate> ordered =
            new ArrayList<RecourseCandidate>(candidates.values());
        RecourseCandidate selected = explicitRecoursee == null
            ? first(ordered)
            : match(ordered, explicitRecoursee);
        if (selected == null) {
            throw new BusinessValidationException(
                "RECOURSEE_NOT_ELIGIBLE",
                explicitRecoursee == null
                    ? "未找到符合保证、质押和背书顺序的被追索人"
                    : "指定被追索人不在允许追索的责任顺序中：" + explicitRecoursee.getIdentifier()
            );
        }
        return new Resolution(selected, ordered);
    }

    /**
     * 新增`PostDiscountCandidates`记录，并补齐主键、时间或状态等持久化字段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param candidates 以业务键组织的candida映射。
     * @param discount 贴现对象，类型为 `DiscountRecord`，作为“addPostDiscountCandidates”处理的输入。
     * @param bill 票据对象，类型为 `BillRecord`，作为“addPostDiscountCandidates”处理的输入。
     * @param recourserParticipantCode recourser相关直接参与者代码。
     * @param recourserKey recourserkey字符串值，具体格式由对应协议字段约束。
     * @param priorRecourses 待处理的priorrecou集合。
     * @param pledgees pledgees对象，类型为 `Set<String>`，作为“addPostDiscountCandidates”处理的输入。
     * @param prohibitedGuarantors prohibitedguarantors对象，类型为 `Set<String>`，作为“addPostDiscountCandidates”处理的输入。
     */
    /**
     * 依据 CPES 非交易分册 §2.12 场景（1）～（4）及（8）组装贴现环节追索候选顺序。
     *
     * <p>实现要点：
     * 1. 回购式贴现已赎回（{@code REDEEMED}）时，原贴入人不可再作为被追索人，跳过贴现后线上追偿直接进入贴现前责任链；
     * 2. 保证增信行或贴现保证人发起追偿（场景 2/3）时，仅追偿贴现机构参与者，返回 {@code true} 阻断落入贴现前链；
     * 3. 贴现行（贴入人）本人发起追索（场景 4）时，将贴现申请人（{@code DISCOUNT_APPLICANT}）作为直接前手纳入首位，
     *    再继续落入贴现前背书链、保证人、承兑人与出票人；
     * 4. 非贴现机构持票人发起追索（场景 1/8）时，按「保证增信行 → 贴现机构 → 贴现保证人」顺序纳入线上追偿候选（跳过已 DVP 失败者），
     *    并将贴现申请人（{@code DISCOUNT_APPLICANT}）纳入其后的贴现前穿透前手链。
     *
     * @param candidates 有序候选映射表。
     * @param discount 最新有效贴现记录，未贴现时为 {@code null}。
     * @param bill 当前票据主档。
     * @param recourserKey 追索人规范化组合键（参与者代码 + 主体识别代码）。
     * @param priorRecourses 历史追索记录，用于跳过已清算失败的线上追偿对象。
     * @param pledgees 质权人受保护集合。
     * @param prohibitedGuarantors 同债务人受限共同保证人集合。
     * @return 若本次追索仅限向贴现机构追偿（场景 2/3）则返回 {@code true}，否则返回 {@code false}。
     */
    private boolean addPostDiscountCandidates(
        Map<String, RecourseCandidate> candidates,
        DiscountRecord discount,
        BillRecord bill,
        String recourserKey,
        List<RecourseRecord> priorRecourses,
        Set<String> pledgees,
        Set<String> prohibitedGuarantors
    ) {
        if (discount == null || "REDEEMED".equals(discount.getBusinessStatus())) {
            return false;
        }
        RecourseCandidate institution = discountCandidate(
            "DISCOUNT_INSTITUTION",
            discount.getInvestorChannelCode(),
            normalizeParticipantCode(discount.getInvestorParticipantCode()),
            discount.getInvestorParticipantIdentifier(),
            discount.getId()
        );
        RecourseCandidate guaranteeEnhancer = discountCandidate(
            "GUARANTEE_ENHANCER",
            discount.getGuaranteeEnhancerChannelCode(),
            normalizeParticipantCode(discount.getGuaranteeEnhancerParticipantCode()),
            discount.getGuaranteeEnhancerParticipantIdentifier(),
            discount.getId()
        );
        RecourseCandidate discountGuarantor = discountCandidate(
            "DISCOUNT_GUARANTOR",
            discount.getDiscountGuarantorChannelCode(),
            normalizeParticipantCode(discount.getDiscountGuarantorParticipantCode()),
            discount.getDiscountGuarantorParticipantIdentifier(),
            discount.getId()
        );
        RecourseCandidate applicant = discountCandidate(
            "DISCOUNT_APPLICANT",
            discount.getApplicantChannelCode(),
            normalizeParticipantCode(discount.getApplicantParticipantCode()),
            discount.getApplicantParticipantIdentifier(),
            discount.getId()
        );
        boolean isGuarantorSide = matchesIdentity(guaranteeEnhancer, recourserKey)
            || matchesIdentity(discountGuarantor, recourserKey);
        if (isGuarantorSide) {
            if (institution != null) {
                addCandidate(
                    candidates,
                    institution,
                    recourserKey,
                    pledgees,
                    prohibitedGuarantors
                );
            }
            return true;
        }
        if (matchesIdentity(institution, recourserKey)) {
            // 场景（4）：贴现行向其前手追索，首推直接前手贴现申请人（贴出人），再沿贴现前背书、保证、承兑与出票链追索。
            if (applicant != null) {
                addCandidate(
                    candidates,
                    applicant,
                    recourserKey,
                    pledgees,
                    prohibitedGuarantors
                );
            }
            return false;
        }
        // 场景（1）&（8）：非贴现机构持票人按「保证增信行 → 贴现行 → 贴现保证人」顺序线上追偿，其后衔接贴现申请人及贴现前前手链。
        Set<String> failedCandidateKeys = failedCandidateKeys(priorRecourses);
        addPostDiscountCandidate(
            candidates,
            guaranteeEnhancer,
            failedCandidateKeys,
            recourserKey,
            pledgees,
            prohibitedGuarantors
        );
        addPostDiscountCandidate(
            candidates,
            institution,
            failedCandidateKeys,
            recourserKey,
            pledgees,
            prohibitedGuarantors
        );
        addPostDiscountCandidate(
            candidates,
            discountGuarantor,
            failedCandidateKeys,
            recourserKey,
            pledgees,
            prohibitedGuarantors
        );
        if (applicant != null) {
            addCandidate(
                candidates,
                applicant,
                recourserKey,
                pledgees,
                prohibitedGuarantors
            );
        }
        return false;
    }

    /**
     * 沿 {@code parent_bill_id} 加载从根票到当前子票的完整血缘链。
     *
     * <p>实现要点：单票无父票或未注入 {@code businessMapper} 时直接返回单元素列表，保持单测零额外查询开销。
     *
     * @param bill 当前票据主档。
     * @return 按从根票到当前子票正序排列的血缘列表。
     */
    private List<BillRecord> loadBillLineage(BillRecord bill) {
        if (bill == null || bill.getParentBillId() == null || businessMapper == null || bill.getPackageNo() == null) {
            return Collections.singletonList(bill);
        }
        List<BillRecord> packageBills = businessMapper.findBillsByPackageNo(bill.getPackageNo());
        if (packageBills == null || packageBills.isEmpty()) {
            return Collections.singletonList(bill);
        }
        Map<Long, BillRecord> byId = new HashMap<Long, BillRecord>();
        for (BillRecord b : packageBills) {
            if (b != null && b.getId() != null) {
                byId.put(b.getId(), b);
            }
        }
        List<BillRecord> lineage = new ArrayList<BillRecord>();
        Set<Long> visited = new HashSet<Long>();
        BillRecord cursor = bill.getId() != null && byId.containsKey(bill.getId()) ? byId.get(bill.getId()) : bill;
        while (cursor != null && (cursor.getId() == null || visited.add(cursor.getId()))) {
            lineage.add(cursor);
            Long pid = cursor.getParentBillId();
            cursor = (pid != null && byId.containsKey(pid)) ? byId.get(pid) : null;
        }
        Collections.reverse(lineage);
        return lineage;
    }

    /**
     * 读取当前子票及其父代血缘上的全部生效保证记录。
     *
     * <p>实现要点：单票无父票时沿用 {@code historyMapper.findActiveGuarantees}；拆包子票按 {@code splitBusinessCaseId}
     * 截断继承父包拆分前已签收生效的保证记录，并按主键倒序返回。
     *
     * @param bill 当前子票主档。
     * @param lineage 根票到当前子票的血缘链。
     * @return 生效保证记录列表。
     */
    private List<GuaranteeRecord> resolveActiveGuarantees(BillRecord bill, List<BillRecord> lineage) {
        if (lineage.size() <= 1 || graphTraceMapper == null || bill.getPackageNo() == null) {
            List<GuaranteeRecord> direct = historyMapper.findActiveGuarantees(bill.getId());
            return direct == null ? Collections.<GuaranteeRecord>emptyList() : direct;
        }
        List<GuaranteeRecord> all = graphTraceMapper.findGuaranteesByPackageNo(bill.getPackageNo());
        if (all == null || all.isEmpty()) {
            return Collections.emptyList();
        }
        Map<Long, List<GuaranteeRecord>> byBillId = new HashMap<Long, List<GuaranteeRecord>>();
        for (GuaranteeRecord g : all) {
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
        List<GuaranteeRecord> merged = new ArrayList<GuaranteeRecord>();
        for (int i = 0; i < lineage.size(); i++) {
            BillRecord node = lineage.get(i);
            List<GuaranteeRecord> list = node.getId() == null ? null : byBillId.get(node.getId());
            if (list == null) {
                continue;
            }
            Long cutoff = (i + 1 < lineage.size()) ? lineage.get(i + 1).getSplitBusinessCaseId() : null;
            for (GuaranteeRecord g : list) {
                if (cutoff != null && g.getBusinessCaseId() != null && g.getBusinessCaseId() > cutoff) {
                    continue;
                }
                merged.add(g);
            }
        }
        Collections.sort(merged, new Comparator<GuaranteeRecord>() {
            @Override
            public int compare(GuaranteeRecord a, GuaranteeRecord b) {
                return Long.compare(b.getId() == null ? 0L : b.getId(), a.getId() == null ? 0L : a.getId());
            }
        });
        return merged;
    }

    /**
     * 读取当前子票及其父代血缘上的有效质押记录。
     *
     * <p>实现要点：优先取本子票有效质押；若当前子票处于已质押状态且本子票无独立记录，则沿父代血缘向上回溯，
     * 并严格按子票 {@code splitBusinessCaseId} 截断，避免父票余票在拆票之后发生的质押串入当前子票。
     *
     * @param bill 当前子票主档。
     * @param lineage 根票到当前子票的血缘链。
     * @return 当前有效质押记录，无质押时返回 {@code null}。
     */
    private PledgeRecord resolveActivePledge(BillRecord bill, List<BillRecord> lineage) {
        PledgeRecord direct = historyMapper.findActivePledge(bill.getId());
        if (direct != null || lineage.size() <= 1 || graphTraceMapper == null || bill.getPackageNo() == null) {
            return direct;
        }
        if (!"已质押".equals(bill.getCirculationFlag())) {
            return null;
        }
        Map<Long, Long> cutoffByBillId = buildLineageCutoffMap(lineage);
        List<PledgeRecord> all = graphTraceMapper.findPledgesByPackageNo(bill.getPackageNo());
        if (all == null) {
            return null;
        }
        PledgeRecord latest = null;
        for (PledgeRecord p : all) {
            if (p != null
                && "ACTIVE".equalsIgnoreCase(p.getApplicationStatus())
                && isWithinLineageCutoff(p.getBillId(), p.getBusinessCaseId(), cutoffByBillId)) {
                latest = p;
            }
        }
        return latest;
    }

    /**
     * 读取当前子票及其父代血缘上的全部生效已签收背书记录（按时间倒序排列）。
     *
     * <p>实现要点：单票无父票时沿用 {@code historyMapper.findAcceptedEndorsements}；拆包子票沿血缘合并父包拆票前背书
     * 与当前子票背书，并在存在生效贴现时仅保留贴现前的背书记录，确保子票背书前手链完整不漏人。
     *
     * @param bill 当前子票主档。
     * @param lineage 根票到当前子票的血缘链。
     * @param discount 最新有效贴现记录，可为空。
     * @return 按发生时间倒序排列的生效背书记录列表。
     */
    private List<EndorsementRecord> resolveAcceptedEndorsements(
        BillRecord bill,
        List<BillRecord> lineage,
        DiscountRecord discount
    ) {
        if (lineage.size() <= 1 || graphTraceMapper == null || bill.getPackageNo() == null) {
            List<EndorsementRecord> direct = historyMapper.findAcceptedEndorsements(bill.getId());
            return direct == null ? Collections.<EndorsementRecord>emptyList() : direct;
        }
        List<EndorsementRecord> all = graphTraceMapper.findEndorsementsByPackageNo(bill.getPackageNo());
        if (all == null || all.isEmpty()) {
            return Collections.emptyList();
        }
        Map<Long, List<EndorsementRecord>> byBillId = new HashMap<Long, List<EndorsementRecord>>();
        for (EndorsementRecord e : all) {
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
        Long discountCaseCutoff = (discount != null && !"REDEEMED".equals(discount.getBusinessStatus()))
            ? discount.getBusinessCaseId() : null;
        List<EndorsementRecord> chronological = new ArrayList<EndorsementRecord>();
        for (int i = 0; i < lineage.size(); i++) {
            BillRecord node = lineage.get(i);
            List<EndorsementRecord> list = node.getId() == null ? null : byBillId.get(node.getId());
            if (list == null) {
                continue;
            }
            Long splitCutoff = (i + 1 < lineage.size()) ? lineage.get(i + 1).getSplitBusinessCaseId() : null;
            for (EndorsementRecord e : list) {
                if (splitCutoff != null && e.getBusinessCaseId() != null && e.getBusinessCaseId() > splitCutoff) {
                    continue;
                }
                if (discountCaseCutoff != null
                    && e.getBusinessCaseId() != null
                    && e.getBusinessCaseId() > discountCaseCutoff) {
                    continue;
                }
                chronological.add(e);
            }
        }
        Collections.reverse(chronological);
        return chronological;
    }

    /**
     * 读取当前子票及其父代血缘上的最新有效贴现记录。
     *
     * <p>实现要点：优先查询当前子票的贴现记录；缺失时沿父代血缘向上检索，并严格按子票 {@code splitBusinessCaseId}
     * 截断，防止父票余票在拆票之后发生的贴现记录错误继承到已拆出的独立子票。
     *
     * @param bill 当前子票主档。
     * @param lineage 根票到当前子票的血缘链。
     * @return 最新有效贴现记录，未贴现时返回 {@code null}。
     */
    private DiscountRecord resolveLatestDiscount(BillRecord bill, List<BillRecord> lineage) {
        DiscountRecord direct = historyMapper.findLatestDiscountForBill(bill.getId());
        if (direct != null || lineage.size() <= 1 || graphTraceMapper == null || bill.getPackageNo() == null) {
            return direct;
        }
        Map<Long, Long> cutoffByBillId = buildLineageCutoffMap(lineage);
        List<DiscountRecord> all = graphTraceMapper.findDiscountsByPackageNo(bill.getPackageNo());
        if (all == null) {
            return null;
        }
        DiscountRecord latest = null;
        for (DiscountRecord d : all) {
            if (d == null
                || !isWithinLineageCutoff(d.getBillId(), d.getBusinessCaseId(), cutoffByBillId)) {
                continue;
            }
            if (!"ACTIVE".equals(d.getBusinessStatus())
                && !"REDEEMED".equals(d.getBusinessStatus())
                && !"OVERDUE".equals(d.getBusinessStatus())) {
                continue;
            }
            if (latest == null
                || Long.compare(d.getId() == null ? 0L : d.getId(), latest.getId() == null ? 0L : latest.getId()) > 0) {
                latest = d;
            }
        }
        return latest;
    }

    /**
     * 构建血缘链各票据节点对应的拆票截断案例主键映射。
     *
     * <p>实现要点：每个父代节点映射到其直接子票的 {@code splitBusinessCaseId}，当前目标子票本身映射为 {@code null}（不截断）。
     *
     * @param lineage 根票到当前子票的血缘链。
     * @return {@code billId -> cutoffBusinessCaseId} 映射（含当前子票键且其值为 {@code null}）。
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
     * 判断某条业务记录是否落入目标子票血缘及父代拆票截断范围之内。
     *
     * <p>实现要点：父代节点在子票拆出之后（{@code businessCaseId > splitBusinessCaseId}）针对余票发生的业务不继承给子票。
     *
     * @param recordBillId 业务记录归属票据主键。
     * @param recordBusinessCaseId 业务记录对应案例主键。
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
     * 按规范化参与者代码与主体识别代码同时校验两方是否为同一参与主体。
     *
     * <p>实现要点：避免同业务办理渠道下银行机构与下辖企业因共享 9 位机构参与者代码而产生误匹配。
     *
     * @param targetKey 目标主体组合键。
     * @param participantCode 待比对参与者代码。
     * @param identifier 待比对主体识别代码。
     * @return 参与者代码与主体识别代码均一致时返回 {@code true}。
     */
    private boolean samePartyIdentity(String targetKey, String participantCode, String identifier) {
        if (targetKey == null || participantCode == null) {
            return false;
        }
        return targetKey.equals(identity(normalizeParticipantCode(participantCode), identifier));
    }

    /**
     * 判断追索候选对象与追索人组合身份键是否完全一致。
     *
     * <p>实现要点：同时校验候选的参与者代码与主体识别代码，防止同渠道企业和机构身份混淆。
     *
     * @param candidate 追索候选记录。
     * @param recourserKey 追索人规范化组合键。
     * @return 同一主体返回 {@code true}。
     */
    private boolean matchesIdentity(RecourseCandidate candidate, String recourserKey) {
        return candidate != null
            && recourserKey != null
            && recourserKey.equals(identity(candidate.getParticipantCode(), candidate.getIdentifier()));
    }

    /**
     * 新增`PostDiscountCandidate`记录，并补齐主键、时间或状态等持久化字段。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param candidates 以业务键组织的candida映射。
     * @param candidate candidate对象，类型为 `RecourseCandidate`，作为“addPostDiscountCandidate”处理的输入。
     * @param failedCandidateKeys 失败candidatekeys对象，类型为 `Set<String>`，作为“addPostDiscountCandidate”处理的输入。
     * @param recourserKey recourserkey字符串值，具体格式由对应协议字段约束。
     * @param pledgees pledgees对象，类型为 `Set<String>`，作为“addPostDiscountCandidate”处理的输入。
     * @param prohibitedGuarantors prohibitedguarantors对象，类型为 `Set<String>`，作为“addPostDiscountCandidate”处理的输入。
     */
    private void addPostDiscountCandidate(
        Map<String, RecourseCandidate> candidates,
        RecourseCandidate candidate,
        Set<String> failedCandidateKeys,
        String recourserKey,
        Set<String> pledgees,
        Set<String> prohibitedGuarantors
    ) {
        if (candidate == null
            || failedCandidateKeys.contains(
                identity(candidate.getParticipantCode(), candidate.getIdentifier())
            )) {
            return;
        }
        addCandidate(
            candidates,
            candidate,
            recourserKey,
            pledgees,
            prohibitedGuarantors
        );
    }

    /**
     * 处理`edCandidateKeys`的拒绝、撤销、回滚或状态恢复分支。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param priorRecourses 待处理的priorrecou集合。
     *
     * @return 返回string结果列表；空集合表示查询成功但无匹配记录。
     */
    private Set<String> failedCandidateKeys(List<RecourseRecord> priorRecourses) {
        Set<String> keys = new HashSet<String>();
        if (priorRecourses == null) {
            return keys;
        }
        for (RecourseRecord recourse : priorRecourses) {
            if ("CLEARING_FAILED".equals(recourse.getRecourseStatus())) {
                keys.add(identity(
                    normalizeParticipantCode(recourse.getRecourseeParticipantCode()),
                    recourse.getRecourseeIdentifier()
                ));
            }
        }
        return keys;
    }

    /**
     * 按业务不变量处理`discountCandidate`涉及的输入、分支和返回值，保持调用方可追踪并返回明确结果。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param partyRole 参与方role字符串值，具体格式由对应协议字段约束。
     * @param channelCode CPES 参与机构渠道代码。
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     * @param identifier 企业或参与主体的唯一识别代码。
     * @param discountId 贴现业务标识。
     *
     * @return 返回 `RecourseCandidate` 类型的处理结果。
     */
    private RecourseCandidate discountCandidate(
        String partyRole,
        String channelCode,
        String participantCode,
        String identifier,
        Long discountId
    ) {
        if (channelCode == null || participantCode == null || identifier == null) {
            return null;
        }
        return new RecourseCandidate(
            partyRole,
            channelCode,
            participantCode,
            identifier,
            "DISCOUNT",
            discountId
        );
    }

    /**
     * 确定`es`的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param candidate candidate对象，类型为 `RecourseCandidate`，作为“matches”处理的输入。
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    private boolean matches(RecourseCandidate candidate, String participantCode) {
        return candidate != null
            && candidate.getParticipantCode().equals(participantCode);
    }

    /**
     * 按参与者代码与主体识别代码去重，并应用追索资格过滤。空主体、追索人自身、质权人和同一债务下的其他保证人不会进入候选链。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param candidates 以业务键组织的candida映射。
     * @param candidate candidate对象，类型为 `RecourseCandidate`，作为“addCandidate”处理的输入。
     * @param recourserKey recourserkey字符串值，具体格式由对应协议字段约束。
     * @param pledgees pledgees对象，类型为 `Set<String>`，作为“addCandidate”处理的输入。
     * @param prohibitedGuarantors prohibitedguarantors对象，类型为 `Set<String>`，作为“addCandidate”处理的输入。
     */
    private void addCandidate(
        Map<String, RecourseCandidate> candidates,
        RecourseCandidate candidate,
        String recourserKey,
        Set<String> pledgees,
        Set<String> prohibitedGuarantors
    ) {
        if (candidate.getParticipantCode() == null
            || candidate.getIdentifier() == null
            || identity(candidate.getParticipantCode(), candidate.getIdentifier())
                .equals(recourserKey)
            || pledgees.contains(identity(
                candidate.getParticipantCode(),
                candidate.getIdentifier()
            ))
            || prohibitedGuarantors.contains(identity(
                candidate.getParticipantCode(),
                candidate.getIdentifier()
            ))) {
            return;
        }
        String key = candidate.getParticipantCode() + "|" + candidate.getIdentifier();
        if (!candidates.containsKey(key)) {
            candidates.put(key, candidate);
        }
    }

    /**
     * 确定`match`的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param candidates 待处理的candid集合。
     * @param explicit explicit对象，类型为 `ParticipantReference`，作为“match”处理的输入。
     *
     * @return 返回 `RecourseCandidate` 类型的处理结果。
     */
    private RecourseCandidate match(
        List<RecourseCandidate> candidates,
        ParticipantReference explicit
    ) {
        String participantCode = participantCode(explicit);
        for (RecourseCandidate candidate : candidates) {
            boolean participantMatch = sameText(candidate.getParticipantCode(), participantCode)
                || (explicit.getChannelCode() != null
                    && sameText(candidate.getParticipantCode(), explicit.getChannelCode())
                    && sameText(candidate.getChannelCode(), explicit.getChannelCode()));
            if (participantMatch
                && sameText(candidate.getIdentifier(), explicit.getIdentifier())) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * 确定首条的规范值，处理空值、优先级或匹配关系。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param candidates 待处理的candid集合。
     *
     * @return 返回 `RecourseCandidate` 类型的处理结果。
     */
    private RecourseCandidate first(List<RecourseCandidate> candidates) {
        return candidates.isEmpty() ? null : candidates.get(0);
    }

    /**
     * 根据当前机构、渠道或业务类别解析并返回参与者代码。
     *
     * <p>实现要点：优先委托动态渠道解析服务把 6 位渠道代码映射为 9 位机构参与者代码；无协作者时回退静态配置。
     *
     * @param participant 参与者对象，类型为 `ParticipantReference`，作为“participantCode”处理的输入。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String participantCode(ParticipantReference participant) {
        if (participant.getChannelCode() == null) {
            return null;
        }
        return normalizeParticipantCode(participant.getChannelCode());
    }

    /**
     * 把渠道代码或参与者代码规范化为 9 位机构参与者代码。
     *
     * <p>实现要点：优先调用 `tradeSupportService.participantCodeForChannel` 解析动态与静态渠道；
     * 单元测试无该协作者时回退静态配置，避免历史 6 位渠道号与 9 位参与者代码不匹配。
     *
     * @param code 渠道代码或参与者代码。
     *
     * @return 规范化后的参与者代码。
     */
    private String normalizeParticipantCode(String code) {
        if (code == null) {
            return null;
        }
        if (tradeSupportService != null) {
            return tradeSupportService.participantCodeForChannel(code);
        }
        SimulatorProperties.Participant configured = properties.findByChannelCode(code);
        return configured == null ? code : configured.getParticipantCode();
    }

    /**
     * 根据当前机构、渠道或业务类别解析并返回渠道。
     *
     * <p>实现要点：优先委托动态渠道解析服务把静态或动态参与者代码解析为 6 位办理渠道；无协作者时回退静态配置。
     *
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String channelFor(String participantCode) {
        if (tradeSupportService != null) {
            return tradeSupportService.channelForParticipant(participantCode);
        }
        SimulatorProperties.Participant configured =
            properties.findByParticipantCode(participantCode);
        return configured == null ? null : configured.getChannelCode();
    }

    /**
     * 根据当前机构、渠道或业务类别解析并返回`identity`。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     * @param identifier 企业或参与主体的唯一识别代码。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String identity(String participantCode, String identifier) {
        return String.valueOf(participantCode) + "|" + String.valueOf(identifier);
    }

    /**
     * 把输入转换或比较为文本所需的规范形式，不产生额外业务写入。
     *
     * <p>实现要点：对输入做纯转换、比较或空值保护，不访问数据库，也不改变业务状态。
     *
     * @param left left字符串值，具体格式由对应协议字段约束。
     * @param right right字符串值，具体格式由对应协议字段约束。
     *
     * @return 条件成立或目标命中时返回 `true`，否则返回 `false`。
     */
    private boolean sameText(String left, String right) {
        return left == null ? right == null : left.equals(right);
    }

    /**
     * `RecourseResponsibilityService` 的内嵌 `Resolution` 类型，用于把相关配置、请求或结果字段组织在所属类型的作用域内。
     *
     * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
     * <p><b>结构说明：</b>核心协作者/状态字段包括 无持久字段；主要入口包括 内部辅助方法。
     * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
     */
    @Value
    public static class Resolution {
        RecourseCandidate selected;
        List<RecourseCandidate> candidates;
    }
}
