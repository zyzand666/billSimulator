package com.finance.billsim.service;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BranchTraderRecord;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.EnterpriseCustomerRecord;
import com.finance.billsim.domain.EnterpriseSettlementAccountRecord;
import com.finance.billsim.domain.EnterpriseTicketAccountRecord;
import com.finance.billsim.persistence.mapper.BusinessSubjectMapper;
import com.finance.billsim.protocol.ParticipantReference;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 企业、账户、机构和交易员的统一准入校验。
 *
 * <p><b>职责契约：</b>业务边界：本类协调领域记录、业务案例、票据状态、消息关系和 Outbox；事务、幂等、乐观锁或业务错误码必须在服务层保持一致，失败路径不能被静默吞掉。
 * <p><b>结构说明：</b>核心协作者/状态字段包括 `mapper`、`properties`、`clock`、`requireActiveChannel`、`requireActiveBranch`、`participantCode`；主要入口包括 `BusinessEntityEligibilityService`、`validateEnterprise`、`validateDirectParticipant`、`validateIndirectParticipant`、`validateEnterpriseExists`、`validateSettlementAccount`、`validateBranchAndTrader`、`validateTradeParty`。
 * <p><b>关键不变量：</b>状态写入必须与关联消息、业务案例或状态事件保持一致，重复请求不得重复产生业务副作用。
 */
@Service
public class BusinessEntityEligibilityService {
    /**
     * 模拟器中以企业票据账户别名承载的金融机构角色。
     *
     * <p>默认虚拟主数据把贴入人、增信人等金融角色表示为同一企业下的票据账户别名；
     * 这些别名在业务上按金融机构处理，避免把模拟器主数据约定误判为真实企业。
     */
    private static final Set<String> FINANCIAL_ROLE_ALIASES = new HashSet<String>(
        java.util.Arrays.asList(
            "A-DISCOUNT-INVESTOR",
            "B-DISCOUNT-INVESTOR",
            "A-ENHANCER",
            "B-ENHANCED",
            "VIRTUAL-BANK-100596",
            "VIRTUAL-BANK-100597",
            "VIRTUAL-BANK-100598",
            "ENT91310000MA1K00596X",
            "ENT91310000MA1K00597X",
            "ENT91310000MA1K00598X",
            "91310000MA1K00596X",
            "91310000MA1K00597X",
            "91310000MA1K00598X"
        )
    );

    private final BusinessSubjectMapper mapper;
    private final SimulatorProperties properties;
    private final BusinessDateProvider businessDateProvider;
    private final JdbcTemplate jdbcTemplate;

    /**
     * 构造 `BusinessEntityEligibilityService` 并保存运行期协作者。注入内容包括：mapper对象，类型为 `BusinessSubjectMapper`，作为“BusinessEntityEligibilityService”处理的输入、properties对象，类型为 `SimulatorProperties`，作为“BusinessEntityEligibilityService”处理的输入、统一业务时钟，测试可注入固定时间
     *
     * <p>实现要点：按依赖倒置原则接收并保存业务协作者，构造器不执行数据库或网络副作用。
     *
     * @param mapper mapper对象，类型为 `BusinessSubjectMapper`，作为“BusinessEntityEligibilityService”处理的输入。
     * @param properties properties对象，类型为 `SimulatorProperties`，作为“BusinessEntityEligibilityService”处理的输入。
     * @param businessDateProvider 票交所业务日期提供者。
     */
    public BusinessEntityEligibilityService(
        BusinessSubjectMapper mapper,
        SimulatorProperties properties,
        BusinessDateProvider businessDateProvider,
        JdbcTemplate jdbcTemplate
    ) {
        this.mapper = mapper;
        this.properties = properties;
        this.businessDateProvider = businessDateProvider;
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 判断直接机构参与者是否属于银行、农村信用社或企业集团财务公司。
     *
     * <p>票交所银票/财票的承兑人、贴现贴入人等必须是金融机构；企业主体不能承担这些角色。
     *
     * @param channelCode 业务办理渠道代码。
     * @param identifier 机构参与者代码。
     * @return 属于银行或财务公司时返回 true。
     */
    public boolean isBankOrFinanceInstitution(String channelCode, String identifier) {
        String type = partyType(channelCode, identifier);
        return "BANK".equals(type) || "FINANCE".equals(type);
    }

    /**
     * 批量加载全部模拟主体角色覆盖映射，避免在账户列表循环中逐条查库。
     *
     * @return 返回以 {@code channelCode|identifier} 为键、角色类型为值的映射。
     */
    public Map<String, String> loadAllPartyRoleTypes() {
        Map<String, String> result = new java.util.HashMap<String, String>();
        jdbcTemplate.query(
            "SELECT business_channel_code, party_identifier, party_type FROM sim_party_role_type",
            resultSet -> {
                String ch = resultSet.getString(1);
                String id = resultSet.getString(2);
                String type = resultSet.getString(3);
                if (ch != null && id != null && type != null) {
                    result.put(ch + "|" + id.trim(), type);
                }
            }
        );
        return result;
    }

    /**
     * 基于预加载的主体角色表与机构主档对象判断贴入人/金融主体资格，不触发数据库查询。
     *
     * @param branch 已加载的直接机构参与者记录。
     * @param partyRoleTypes 预加载的 {@code sim_party_role_type} 映射。
     * @return 属于银行或财务公司时返回 true。
     */
    public boolean isBankOrFinanceInstitution(
        BranchParticipantRecord branch,
        Map<String, String> partyRoleTypes
    ) {
        if (branch == null
            || branch.getBusinessChannelCode() == null
            || branch.getParticipantCode() == null) {
            return false;
        }
        String normalized = branch.getParticipantCode().trim();
        String type;
        if (FINANCIAL_ROLE_ALIASES.contains(normalized)) {
            type = "BANK";
        } else if (partyRoleTypes != null
            && partyRoleTypes.containsKey(branch.getBusinessChannelCode() + "|" + normalized)) {
            type = partyRoleTypes.get(branch.getBusinessChannelCode() + "|" + normalized);
        } else if ("BT01".equals(branch.getBranchType())) {
            type = "BANK";
        } else {
            String branchClass = branch.getBranchClass();
            if ("101".equals(branchClass)
                || "301".equals(branchClass)
                || (branchClass != null && branchClass.matches("20[1-8]"))) {
                type = "BANK";
            } else {
                type = "INSTITUTION";
            }
        }
        return "BANK".equals(type) || "FINANCE".equals(type);
    }

    /**
     * 解析主体角色类型。
     *
     * <p>优先读取模拟器角色别名表，其次按直接机构主数据，最后按企业主数据判断。
     *
     * @param channelCode 业务办理渠道代码。
     * @param identifier 主体识别代码。
     * @return 返回 BANK、FINANCE、INSTITUTION、ENTERPRISE；无法解析时返回 null。
     */
    public String partyType(String channelCode, String identifier) {
        if (channelCode == null || identifier == null) {
            return null;
        }
        String normalized = identifier.trim();
        if (FINANCIAL_ROLE_ALIASES.contains(normalized)) {
            return "BANK";
        }
        List<String> rows = jdbcTemplate.query(
            "SELECT party_type FROM sim_party_role_type "
                + "WHERE business_channel_code = ? AND party_identifier = ?",
            new Object[] { channelCode, normalized },
            (resultSet, rowNum) -> resultSet.getString(1)
        );
        if (!rows.isEmpty()) {
            return rows.get(0);
        }
        BranchParticipantRecord institution = mapper.findBranch(channelCode, normalized);
        if (institution != null) {
            if ("BT01".equals(institution.getBranchType())) {
                return "BANK";
            }
            String branchClass = institution.getBranchClass();
            if ("101".equals(branchClass) || "301".equals(branchClass)) {
                return "BANK";
            }
            if (branchClass != null && branchClass.matches("20[1-8]")) {
                return "BANK";
            }
            return "INSTITUTION";
        }
        EnterpriseCustomerRecord enterprise =
            mapper.findEnterpriseByIdentifier(channelCode, normalized);
        return enterprise == null ? null : "ENTERPRISE";
    }

    /**
     * 判断主体是否为已报备企业。
     *
     * @param channelCode 业务办理渠道代码。
     * @param identifier 主体识别代码。
     * @return 企业存在且有效时返回 true。
     */
    public boolean isEnterprise(String channelCode, String identifier) {
        if (channelCode == null || identifier == null) {
            return false;
        }
        EnterpriseCustomerRecord enterprise =
            mapper.findEnterpriseByIdentifier(channelCode, identifier);
        return enterprise != null && "ACTIVE".equals(enterprise.getCustomerStatus());
    }

    /**
     * 判断两个报文主体是否为同一法律主体。
     *
     * <p>优先按统一社会信用代码比较；机构参与者按机构代码比较；无法解析时回退到
     * 报文主体识别代码比较。
     *
     * @param leftChannel 左侧渠道。
     * @param leftIdentifier 左侧主体识别代码。
     * @param rightChannel 右侧渠道。
     * @param rightIdentifier 右侧主体识别代码。
     * @return 同一主体时返回 true。
     */
    public boolean sameLegalEntity(
        String leftChannel,
        String leftIdentifier,
        String rightChannel,
        String rightIdentifier
    ) {
        if (leftChannel == null
            || leftIdentifier == null
            || rightChannel == null
            || rightIdentifier == null) {
            return false;
        }
        EnterpriseCustomerRecord left =
            mapper.findEnterpriseByIdentifier(leftChannel, leftIdentifier);
        EnterpriseCustomerRecord right =
            mapper.findEnterpriseByIdentifier(rightChannel, rightIdentifier);
        if (left != null && right != null) {
            if (left.getSocCode() != null && right.getSocCode() != null) {
                return left.getSocCode().equals(right.getSocCode());
            }
            return left.getId() != null && left.getId().equals(right.getId());
        }
        BranchParticipantRecord leftBranch = mapper.findBranch(leftChannel, leftIdentifier);
        BranchParticipantRecord rightBranch = mapper.findBranch(rightChannel, rightIdentifier);
        if (leftBranch != null && rightBranch != null) {
            return leftBranch.getParticipantCode().equals(rightBranch.getParticipantCode());
        }
        return leftIdentifier.equals(rightIdentifier);
    }

    /**
     * 判断主体是否为已报备的直接机构参与者。
     *
     * @param channelCode 业务办理渠道代码。
     * @param identifier 机构参与者代码。
     * @return 机构存在时返回 true。
     */
    public boolean isBranch(String channelCode, String identifier) {
        return channelCode != null
            && identifier != null
            && mapper.findBranch(channelCode, identifier) != null;
    }

    /**
     * 判断标识是否为 18 位统一社会信用代码形态。
     *
     * @param identifier 主体识别代码。
     * @return 符合 18 位大写字母/数字时返回 true。
     */
    public boolean looksLikeSocialCode(String identifier) {
        return identifier != null && identifier.matches("[0-9A-Z]{18}");
    }

    /**
     * 校验企业涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param identifier 企业或参与主体的唯一识别代码。
     *
     * @return 返回读取、创建或更新后的 `EnterpriseCustomerRecord` 记录。
     */
    public EnterpriseCustomerRecord validateEnterprise(
        String channelCode,
        String identifier
    ) {
        if (channelCode == null || identifier == null) {
            throw new BusinessValidationException(
                "BUSINESS_ENTITY_MISSING",
                "缺少业务办理渠道或企业主体识别代码"
            );
        }
        BusinessChannelRecord channel = requireActiveChannel(channelCode);
        if (!isSupplyChainPlatform(channel)) {
            requireActiveBranch(channelCode, participantCode(channelCode));
        }

        EnterpriseCustomerRecord enterprise =
            mapper.findEnterpriseByIdentifier(channelCode, identifier);
        if (enterprise == null) {
            throw new BusinessValidationException(
                "ENTERPRISE_NOT_REPORTED",
                "企业未在业务办理渠道 " + channelCode + " 报备：" + identifier
            );
        }
        if (!"ACTIVE".equals(enterprise.getCustomerStatus())) {
            throw new BusinessValidationException(
                "ENTERPRISE_NOT_ACTIVE",
                "企业状态不允许办理票据业务：" + enterprise.getCustomerName()
            );
        }

        // 企业标识和统一社会信用代码在不同报文中都可能出现，需同时尝试两种主键。
        EnterpriseTicketAccountRecord ticketAccount =
            mapper.findTicketAccount(channelCode, identifier);
        if (ticketAccount == null) {
            ticketAccount = mapper.findTicketAccount(
                channelCode,
                enterprise.getSubjectIdentifier()
            );
        }
        if (ticketAccount == null || !"ACTIVE".equals(ticketAccount.getAccountStatus())) {
            throw new BusinessValidationException(
                "TICKET_ACCOUNT_NOT_ACTIVE",
                "企业没有有效的票据账户：" + identifier
            );
        }
        if (mapper.countActiveSettlementAccounts(enterprise.getId()) == 0) {
            throw new BusinessValidationException(
                "SETTLEMENT_ACCOUNT_NOT_ACTIVE",
                "企业没有有效的银行结算账户：" + identifier
            );
        }
        return enterprise;
    }

    /**
     * 校验直接参与者参与者涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param participantIdentifier 参与者相关主体识别代码。
     */
    public void validateDirectParticipant(
        String channelCode,
        String participantIdentifier
    ) {
        if (channelCode == null || participantIdentifier == null) {
            throw new BusinessValidationException(
                "DIRECT_PARTICIPANT_MISSING",
                "缺少业务办理渠道或直接业务主体识别代码"
            );
        }
        // 直接参与者可能是企业，也可能是机构参与者，按主数据实际类型分流。
        EnterpriseCustomerRecord enterprise =
            mapper.findEnterpriseByIdentifier(channelCode, participantIdentifier);
        if (enterprise != null) {
            validateEnterprise(channelCode, participantIdentifier);
            return;
        }
        requireActiveChannel(channelCode);
        requireActiveBranch(channelCode, participantIdentifier);
    }

    /**
     * 校验`IndirectParticipant`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param identifier 企业或参与主体的唯一识别代码。
     * @param identificationType identification类型代码。
     * @param bankOpenBranchId bankopen分支机构业务标识。
     *
     * @return 返回读取、创建或更新后的 `EnterpriseCustomerRecord` 记录。
     */
    public EnterpriseCustomerRecord validateIndirectParticipant(
        String channelCode,
        String identifier,
        ParticipantReference.IdentificationType identificationType,
        String bankOpenBranchId
    ) {
        if (channelCode == null || identifier == null) {
            throw new BusinessValidationException(
                "PARTICIPANT_IDENTIFIER_MISSING",
                "主体未填写 SocCode，也未按 DistTp 提供票据账户或银行结算账户"
            );
        }
        // DT02 使用银行结算账户时，开户行也是主体连续性的组成部分。
        if (identificationType == ParticipantReference.IdentificationType.BANK_ACCOUNT) {
            EnterpriseSettlementAccountRecord account =
                validateSettlementAccount(channelCode, identifier, bankOpenBranchId);
            if (!channelCode.equals(account.getBusinessChannelCode())) {
                throw new BusinessValidationException(
                    "SETTLEMENT_ACCOUNT_CHANNEL_MISMATCH",
                    "银行结算账户不属于报文业务办理渠道：" + channelCode
                );
            }
        }
        return validateEnterprise(channelCode, identifier);
    }

    /**
     * 校验`EnterpriseExists`涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param identifier 企业或参与主体的唯一识别代码。
     *
     * @return 返回读取、创建或更新后的 `EnterpriseCustomerRecord` 记录。
     */
    public EnterpriseCustomerRecord validateEnterpriseExists(
        String channelCode,
        String identifier
    ) {
        EnterpriseCustomerRecord enterprise =
            mapper.findEnterpriseByIdentifier(channelCode, identifier);
        if (enterprise == null) {
            throw new BusinessValidationException(
                "ENTERPRISE_NOT_REPORTED",
                "企业未在业务办理渠道 " + channelCode + " 报备：" + identifier
            );
        }
        return enterprise;
    }

    /**
     * 把业务报文中的开户行机构参与者代码解析为企业账户使用的 12 位支付系统行号。
     *
     * <p>实现要点：优先读取当前业务渠道下机构参与者主数据的 `systemBankCode`；仅在渠道内
     * 机构主数据未配置有效 12 位行号时，才对 9 位 `OpenBrId` 使用左补 3 个 0 的兼容规则。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param openBankId 业务报文中的开户行机构参与者代码。
     *
     * @return 返回解析后的支付系统行号；输入为空时原样返回。
     */
    public String resolveSettlementBankCode(String channelCode, String openBankId) {
        if (openBankId == null) {
            return null;
        }
        String resolvedBranchId = resolveParticipantCode(openBankId);
        BranchParticipantRecord branch = channelCode == null
            ? null
            : mapper.findBranch(channelCode, resolvedBranchId);
        if (branch == null && !resolvedBranchId.equals(openBankId)) {
            branch = channelCode == null
                ? mapper.findBranchByParticipantCode(resolvedBranchId)
                : mapper.findBranch(channelCode, openBankId);
            if (branch == null) {
                branch = mapper.findBranchByParticipantCode(resolvedBranchId);
            }
        }
        String systemBankCode = branch == null ? null : branch.getSystemBankCode();
        if (systemBankCode != null && systemBankCode.matches("\\d{12}")) {
            return systemBankCode;
        }
        // OpenBrId 是 9 位开户行机构参与者代码，AcctSvcr 是 12 位大额支付系统行号。
        return resolvedBranchId.matches("\\d{9}")
            ? "000" + resolvedBranchId
            : resolvedBranchId;
    }

    /**
     * 按渠道解析开户行代码后校验银行结算账户。
     *
     * <p>实现要点：先把业务报文中的 9 位开户机构代码映射为支付系统行号，再复用账户号码和行号校验入口。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param accountNo 结算或票据账户号码。
     * @param openBankId 业务报文中的开户行机构参与者代码。
     *
     * @return 返回读取、创建或更新后的 `EnterpriseSettlementAccountRecord` 记录。
     */
    public EnterpriseSettlementAccountRecord validateSettlementAccount(
        String channelCode,
        String accountNo,
        String openBankId
    ) {
        String resolvedBankCode = resolveSettlementBankCode(channelCode, openBankId);
        if (channelCode != null && !channelCode.trim().isEmpty()) {
            EnterpriseSettlementAccountRecord scoped =
                mapper.findSettlementAccountByChannel(channelCode, accountNo, resolvedBankCode);
            if (scoped == null && resolvedBankCode != null && resolvedBankCode.matches("\\d{9}")) {
                scoped = mapper.findSettlementAccountByChannel(
                    channelCode,
                    accountNo,
                    "000" + resolvedBankCode
                );
            }
            if (scoped != null) {
                return requireActiveSettlementAccount(scoped);
            }
        }
        return validateSettlementAccount(accountNo, resolvedBankCode);
    }

    /**
     * 校验结算账户涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param accountNo 结算或票据账户号码。
     * @param openBankId openbank业务标识。
     *
     * @return 返回读取、创建或更新后的 `EnterpriseSettlementAccountRecord` 记录。
     */
    public EnterpriseSettlementAccountRecord validateSettlementAccount(
        String accountNo,
        String openBankId
    ) {
        EnterpriseSettlementAccountRecord account =
            mapper.findSettlementAccount(accountNo, openBankId);
        if (account == null && openBankId != null && openBankId.matches("\\d{9}")) {
            // 未提供渠道级机构主数据时保留兼容兜底，允许左补 3 个 0 命中账户主数据。
            account = mapper.findSettlementAccount(accountNo, "000" + openBankId);
        }
        return requireActiveSettlementAccount(account);
    }

    /**
     * 校验已查得的结算账户记录是否有效且处于生效区间。
     *
     * @param account 待校验结算账户记录。
     *
     * @return 校验通过时返回原结算账户记录。
     */
    private EnterpriseSettlementAccountRecord requireActiveSettlementAccount(
        EnterpriseSettlementAccountRecord account
    ) {
        LocalDate today = businessDateProvider.currentDate();
        if (account == null
            || !"ACTIVE".equals(account.getAccountStatus())
            || (account.getEffectiveFrom() != null && today.isBefore(account.getEffectiveFrom()))
            || (account.getEffectiveTo() != null && !today.isBefore(account.getEffectiveTo()))) {
            throw new BusinessValidationException(
                "SETTLEMENT_ACCOUNT_INVALID",
                "银行结算账户不存在、已失效或不在生效区间"
            );
        }
        return account;
    }

    /**
     * 校验分支机构交易员涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     * @param userId user业务标识。
     *
     * @return 返回读取、创建或更新后的 `BranchTraderRecord` 记录。
     */
    public BranchTraderRecord validateBranchAndTrader(
        String participantCode,
        String userId
    ) {
        String resolvedCode = resolveParticipantCode(participantCode);
        BranchParticipantRecord branch =
            mapper.findBranchByParticipantCode(resolvedCode);
        if (branch == null || !isActiveBranchStatus(branch.getBranchStatus())) {
            throw new BusinessValidationException(
                "BRANCH_NOT_ACTIVE",
                "机构参与者不存在或已失效：" + participantCode
            );
        }
        LocalDate today = businessDateProvider.currentDate();
        if ((branch.getProductBeginDate() != null
                && today.isBefore(branch.getProductBeginDate()))
            || (branch.getProductEndDate() != null
                && !today.isBefore(branch.getProductEndDate()))) {
            throw new BusinessValidationException(
                "BRANCH_PRODUCT_EXPIRED",
                "机构参与者产品不在有效期内：" + participantCode
            );
        }
        BranchTraderRecord trader = mapper.findTrader(
            branch.getBusinessChannelCode(),
            resolvedCode,
            userId
        );
        if (trader == null
            || (!"ACTIVE".equals(trader.getUserStatus())
                && !"US01".equals(trader.getUserStatus()))) {
            throw new BusinessValidationException(
                "TRADER_NOT_ACTIVE",
                "交易员不存在或已失效：" + participantCode + "/" + userId
            );
        }
        return trader;
    }

    /**
     * 校验交易参与方涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：先校验输入、业务主体、票据状态或权限，失败时停止处理。
     *
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     * @param userId user业务标识。
     */
    public void validateTradeParty(
        String participantCode,
        String userId
    ) {
        validateBranchAndTrader(participantCode, userId);
    }

    /**
     * 仅校验交易机构参与者状态及产品有效期，不强制要求用户为交易员（适用于再贴现 CES.020/022/025）。
     *
     * @param participantCode 9 位机构参与者代码。
     */
    public void validateActiveTradeBranch(String participantCode) {
        String resolvedCode = resolveParticipantCode(participantCode);
        BranchParticipantRecord branch =
            mapper.findBranchByParticipantCode(resolvedCode);
        if (branch == null || !isActiveBranchStatus(branch.getBranchStatus())) {
            throw new BusinessValidationException(
                "BRANCH_NOT_ACTIVE",
                "机构参与者不存在或已失效：" + participantCode
            );
        }
        LocalDate today = businessDateProvider.currentDate();
        if ((branch.getProductBeginDate() != null
                && today.isBefore(branch.getProductBeginDate()))
            || (branch.getProductEndDate() != null
                && !today.isBefore(branch.getProductEndDate()))) {
            throw new BusinessValidationException(
                "BRANCH_PRODUCT_EXPIRED",
                "机构参与者产品不在有效期内：" + participantCode
            );
        }
    }

    /**
     * 校验主动渠道涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：检查关键分支；约束不满足时直接抛出带错误码的异常。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param channelCode CPES 参与机构渠道代码。
     */
    private BusinessChannelRecord requireActiveChannel(String channelCode) {
        BusinessChannelRecord channel = mapper.findChannel(channelCode);
        if (channel == null || !"ACTIVE".equals(channel.getChannelStatus())) {
            throw new BusinessValidationException(
                "BUSINESS_CHANNEL_NOT_ACTIVE",
                "业务办理渠道不存在或已失效：" + channelCode
            );
        }
        LocalDate today = businessDateProvider.currentDate();
        if ((channel.getEffectiveFrom() != null
                && today.isBefore(channel.getEffectiveFrom()))
            || (channel.getEffectiveTo() != null
                && !today.isBefore(channel.getEffectiveTo()))) {
            throw new BusinessValidationException(
                "BUSINESS_CHANNEL_OUT_OF_PERIOD",
                "业务办理渠道不在生效区间：" + channelCode
            );
        }
        return channel;
    }

    /**
     * 判断业务办理渠道是否为供应链平台（无直接机构参与者）。
     *
     * @param channel 业务办理渠道记录。
     * @return 供应链平台返回 true。
     */
    private boolean isSupplyChainPlatform(BusinessChannelRecord channel) {
        if (channel == null) {
            return false;
        }
        String type = channel.getChannelType();
        return "MT05".equals(type) || "SUPPLY_CHAIN".equals(type);
    }

    /**
     * 校验主动分支机构涉及的前置条件；不满足时抛出带业务错误码的异常，阻止后续写入。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * <p>失败语义：业务不变量不满足时抛出 BusinessValidationException，并携带稳定错误码。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回读取、创建或更新后的 `BranchParticipantRecord` 记录。
     */
    private BranchParticipantRecord requireActiveBranch(
        String channelCode,
        String participantCode
    ) {
        // 承接关系生效后被承接机构及其用户状态为注销，后续业务应解析到承接机构。
        String resolvedCode = resolveParticipantCode(participantCode);
        BranchParticipantRecord branch = mapper.findBranchByParticipantCode(resolvedCode);
        if (branch == null) {
            branch = mapper.findBranch(channelCode, resolvedCode);
        }
        if (branch == null || !isActiveBranchStatus(branch.getBranchStatus())) {
            throw new BusinessValidationException(
                "BRANCH_NOT_ACTIVE",
                "机构参与者不存在或已失效：" + participantCode
            );
        }
        return branch;
    }

    /**
     * 沿已生效的承接关系把被承接机构代码解析为当前承接机构代码。
     *
     * <p>实现要点：只跟随 `relation_status=ACTIVE` 且生效日不晚于当前业务日的关系，
     * 最多跟随 10 跳并去重，防止脏数据形成环。
     *
     * @param participantCode 报文中的机构参与者代码。
     *
     * @return 返回当前承接机构代码；没有承接关系时返回原代码。
     */
    public String resolveParticipantCode(String participantCode) {
        String current = participantCode;
        Set<String> visited = new HashSet<String>();
        visited.add(current);
        for (int hop = 0; hop < 10; hop++) {
            Map<String, Object> relation = mapper.findEffectiveBranchRelationByOriginal(
                current,
                businessDateProvider.currentDate()
            );
            if (relation == null) {
                return current;
            }
            String next = relationValue(relation, "current_participant_code");
            if (next == null || next.isEmpty() || !visited.add(next)) {
                return current;
            }
            current = next;
        }
        return current;
    }

    /**
     * 按列名忽略下划线读取承接关系查询结果，兼容不同数据库驱动的列名风格。
     *
     * @param relation 承接关系查询结果。
     * @param key 目标列名。
     *
     * @return 返回列值；未命中时返回 null。
     */
    private String relationValue(Map<String, Object> relation, String key) {
        String normalized = key.replace("_", "").toLowerCase();
        for (Map.Entry<String, Object> entry : relation.entrySet()) {
            if (entry.getKey().replace("_", "").toLowerCase().equals(normalized)) {
                return entry.getValue() == null ? null : String.valueOf(entry.getValue());
            }
        }
        return null;
    }

    /**
     * 根据当前机构、渠道或业务类别解析并返回参与者代码。
     *
     * <p>实现要点：按方法体完成输入转换和结果组装；该方法没有额外的数据库、消息或外部系统副作用。
     *
     * @param channelCode CPES 参与机构渠道代码。
     *
     * @return 返回规范化后的字符串结果。
     */
    private String participantCode(String channelCode) {
        if (properties.getParticipantA().getChannelCode().equals(channelCode)) {
            return properties.getParticipantA().getParticipantCode();
        }
        if (properties.getParticipantB().getChannelCode().equals(channelCode)) {
            return properties.getParticipantB().getParticipantCode();
        }
        SimulatorProperties.Participant participant =
            properties.findByChannelCode(channelCode);
        if (participant != null) {
            return participant.getParticipantCode();
        }
        // 动态新接入渠道不在静态配置中，从机构参与者主数据解析该渠道下首个有效 9 位机构代码。
        for (BranchParticipantRecord branch : mapper.findBranches()) {
            if (channelCode.equals(branch.getBusinessChannelCode())
                && isActiveBranchStatus(branch.getBranchStatus())
                && branch.getParticipantCode() != null
                && !branch.getParticipantCode().trim().isEmpty()) {
                return branch.getParticipantCode().trim();
            }
        }
        return channelCode;
    }

    /**
     * 判断机构参与者状态是否为活动状态。
     *
     * <p>实现要点：规范代码 ST01 和历史代码 ACTIVE 都按活动处理，其余状态视为不可用。
     *
     * @param value 机构参与者状态。
     *
     * @return 活动状态返回 true。
     */
    private boolean isActiveBranchStatus(String value) {
        return "ST01".equals(value) || "ACTIVE".equals(value);
    }
}
