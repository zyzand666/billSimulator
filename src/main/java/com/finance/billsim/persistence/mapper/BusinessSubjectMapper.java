package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.ActiveManagementAccountRecord;
import com.finance.billsim.domain.BranchParticipantRecord;
import com.finance.billsim.domain.BranchTraderRecord;
import com.finance.billsim.domain.BusinessChannelRecord;
import com.finance.billsim.domain.BusinessEntityEventRecord;
import com.finance.billsim.domain.EnterpriseAttachmentRecord;
import com.finance.billsim.domain.EnterpriseCustomerRecord;
import com.finance.billsim.domain.EnterpriseSettlementAccountRecord;
import com.finance.billsim.domain.EnterpriseSupplementRecord;
import com.finance.billsim.domain.EnterpriseTicketAccountRecord;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 渠道、机构、交易员、企业和账户主数据持久化。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `findChannel`、`findChannels`、`insertChannel`、`updateChannel`、`findBranch`、`findBranchByParticipantCode`、`findBranches`、`insertBranch`；查询是否为空、更新是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。
 */
@Mapper
public interface BusinessSubjectMapper {
    /**
     * 从数据库读取渠道，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param channelCode CPES 参与机构渠道代码。
     *
     * @return 返回匹配的 `BusinessChannelRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    BusinessChannelRecord findChannel(@Param("channelCode") String channelCode);
    /**
     * 从数据库读取`Channels`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回业务渠道记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<BusinessChannelRecord> findChannels();
    /**
     * 向数据库写入渠道记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertChannel(BusinessChannelRecord record);
    /**
     * 按 SQL 条件更新渠道字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updateChannel(BusinessChannelRecord record);

    /**
     * 从数据库读取分支机构，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回匹配的 `BranchParticipantRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    BranchParticipantRecord findBranch(
        @Param("channelCode") String channelCode,
        @Param("participantCode") String participantCode
    );
    /**
     * 从数据库读取分支机构参与者代码，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回匹配的 `BranchParticipantRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    BranchParticipantRecord findBranchByParticipantCode(
        @Param("participantCode") String participantCode
    );
    /**
     * 从数据库读取`Branches`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回分支机构参与者记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<BranchParticipantRecord> findBranches();
    /**
     * 向数据库写入分支机构记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertBranch(BranchParticipantRecord record);
    /**
     * 按 SQL 条件更新分支机构字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updateBranch(BranchParticipantRecord record);

    /**
     * 从数据库读取交易员，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param participantCode 参与者代码字符串值，具体格式由对应协议字段约束。
     * @param userId user业务标识。
     *
     * @return 返回匹配的 `BranchTraderRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    BranchTraderRecord findTrader(
        @Param("channelCode") String channelCode,
        @Param("participantCode") String participantCode,
        @Param("userId") String userId
    );
    /**
     * 从数据库读取`Traders`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回分支机构交易员记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<BranchTraderRecord> findTraders();
    /**
     * 向数据库写入交易员记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertTrader(BranchTraderRecord record);
    /**
     * 按 SQL 条件更新交易员字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updateTrader(BranchTraderRecord record);

    /**
     * 从数据库读取`BranchRelation`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param relationType 父子报文在业务流程中的关系类型。
     * @param originalParticipantCode original相关直接参与者代码。
     * @param currentParticipantCode current相关直接参与者代码。
     *
     * @return 返回匹配的 `Map<String, Object>`；未命中时按方法实现返回 `null` 或空结果。
     */
    Map<String, Object> findBranchRelation(
        @Param("relationType") String relationType,
        @Param("originalParticipantCode") String originalParticipantCode,
        @Param("currentParticipantCode") String currentParticipantCode
    );
    /**
     * 向数据库写入`BranchRelation`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param relationType 父子报文在业务流程中的关系类型。
     * @param originalParticipantCode original相关直接参与者代码。
     * @param currentParticipantCode current相关直接参与者代码。
     * @param effectiveDate effective日期业务日期。
     */
    void insertBranchRelation(
        @Param("relationType") String relationType,
        @Param("originalParticipantCode") String originalParticipantCode,
        @Param("currentParticipantCode") String currentParticipantCode,
        @Param("effectiveDate") LocalDate effectiveDate
    );
    /**
     * 按 SQL 条件更新`BranchRelationEffectiveDate`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param relationType 父子报文在业务流程中的关系类型。
     * @param originalParticipantCode original相关直接参与者代码。
     * @param currentParticipantCode current相关直接参与者代码。
     * @param effectiveDate effective日期业务日期。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updateBranchRelationEffectiveDate(
        @Param("relationType") String relationType,
        @Param("originalParticipantCode") String originalParticipantCode,
        @Param("currentParticipantCode") String currentParticipantCode,
        @Param("effectiveDate") LocalDate effectiveDate
    );

    /**
     * 按被承接机构与承接机构更新当前有效承接关系的生效日期，避免 CC01 重复新增有效关系。
     *
     * @param originalParticipantCode 被承接机构参与者代码。
     * @param currentParticipantCode 承接机构参与者代码。
     * @param effectiveDate 新承接生效日期。
     *
     * @return 返回受影响行数。
     */
    int updateActiveBranchRelationEffectiveDate(
        @Param("originalParticipantCode") String originalParticipantCode,
        @Param("currentParticipantCode") String currentParticipantCode,
        @Param("effectiveDate") LocalDate effectiveDate
    );

    /**
     * 查询已生效的承接关系，用于把被承接机构解析为承接机构。
     *
     * @param originalParticipantCode 被承接机构参与者代码。
     * @param businessDate 当前票交所业务日期。
     *
     * @return 返回已生效关系；没有时返回 null。
     */
    Map<String, Object> findEffectiveBranchRelationByOriginal(
        @Param("originalParticipantCode") String originalParticipantCode,
        @Param("businessDate") LocalDate businessDate
    );

    /**
     * 查询指定被承接机构和承接机构之间的有效关系，不限定变更类型。
     *
     * @param originalParticipantCode 被承接机构参与者代码。
     * @param currentParticipantCode 承接机构参与者代码。
     *
     * @return 返回有效关系；没有时返回 null。
     */
    Map<String, Object> findActiveBranchRelation(
        @Param("originalParticipantCode") String originalParticipantCode,
        @Param("currentParticipantCode") String currentParticipantCode
    );

    /**
     * 撤销指定被承接机构和承接机构之间的有效关系。
     *
     * @param originalParticipantCode 被承接机构参与者代码。
     * @param currentParticipantCode 承接机构参与者代码。
     * @param revokedDate 撤销生效日期。
     *
     * @return 返回受影响行数。
     */
    int revokeBranchRelation(
        @Param("originalParticipantCode") String originalParticipantCode,
        @Param("currentParticipantCode") String currentParticipantCode,
        @Param("revokedDate") LocalDate revokedDate
    );

    /**
     * 统计指定被承接机构仍有效的承接关系数量。
     *
     * @param originalParticipantCode 被承接机构参与者代码。
     *
     * @return 返回有效关系数量。
     */
    int countEffectiveBranchRelationsByOriginal(
        @Param("originalParticipantCode") String originalParticipantCode
    );

    /**
     * 查询指定被承接机构当前全部有效（ACTIVE）的承接关系，供重复承接和环路校验使用。
     *
     * @param originalParticipantCode 被承接机构参与者代码。
     *
     * @return 返回有效承接关系列表。
     */
    List<Map<String, Object>> findActiveBranchRelationsByOriginal(
        @Param("originalParticipantCode") String originalParticipantCode
    );

    /**
     * 查询截至指定业务日期已到生效日的全部有效（ACTIVE）承接关系，供切日自动生效扫描使用。
     *
     * @param businessDate 目标票交所业务日期。
     *
     * @return 返回已到期有效承接关系列表。
     */
    List<Map<String, Object>> findDueActiveBranchRelations(
        @Param("businessDate") LocalDate businessDate
    );

    /**
     * 查询指定承接机构截至业务日期已生效承接的原机构关系列表，用于信用快照合并统计。
     *
     * @param currentParticipantCode 承接机构参与者代码。
     * @param businessDate 当前票交所业务日期。
     *
     * @return 返回已生效承接关系列表。
     */
    List<Map<String, Object>> findEffectiveBranchRelationsByCurrent(
        @Param("currentParticipantCode") String currentParticipantCode,
        @Param("businessDate") LocalDate businessDate
    );

    /**
     * 按业务办理渠道、账号和开户行行号查询唯一银行结算账户。
     *
     * @param channelCode 业务办理渠道代码。
     * @param accountNo 银行结算账号。
     * @param openBankId 12 位开户行支付系统行号。
     *
     * @return 返回匹配的结算账户；未命中时返回 null。
     */
    EnterpriseSettlementAccountRecord findSettlementAccountByChannel(
        @Param("channelCode") String channelCode,
        @Param("accountNo") String accountNo,
        @Param("openBankId") String openBankId
    );

    /**
     * 查询指定被增信主体的有效增信记录，用于 MEM.012.001 增信信息组装。
     *
     * @param subjectIdentifier 被增信主体识别代码。
     *
     * @return 返回有效增信记录列表。
     */
    List<Map<String, Object>> findCreditEnhancementsForSubject(
        @Param("subjectIdentifier") String subjectIdentifier
    );

    /**
     * 查询指定票据（含子票区间）当前待签收业务，用于 CI01 支付信用查询。
     *
     * @param packageNo 30 位票据（包）号。
     * @param subrange 子票区间（12位起,12位止），不可拆分票据或无区间时可为空。
     * @param allowWholePackage 未拆票整包是否允许匹配空/0 子票区间的案例。
     *
     * @return 返回待签收业务案例；没有时返回 null。
     */
    Map<String, Object> findLatestPendingBusinessCase(
        @Param("packageNo") String packageNo,
        @Param("subrange") String subrange,
        @Param("allowWholePackage") boolean allowWholePackage
    );

    /**
     * 查询票据最近一笔已签收背书，用于 CI02 上一手背书人查询。
     *
     * @param billId 票据主键。
     *
     * @return 返回最近一笔已签收背书；没有时返回 null。
     */
    Map<String, Object> findLatestAcceptedEndorsement(@Param("billId") Long billId);

    /**
     * 查询票据当前有效质押，用于 CI03 出质人查询。
     *
     * @param billId 票据主键。
     *
     * @return 返回当前有效质押；没有时返回 null。
     */
    Map<String, Object> findActivePledge(@Param("billId") Long billId);

    /**
     * 统计结算账户是否仍被存量票据、质押、贴现、追索或待清算业务引用。
     *
     * <p>实现要点：票据按主体识别代码检查承兑人、持票人、出票人和收款人；
     * 质押、贴现和追索按主体识别代码检查；支付和追索清算按账户号检查。
     *
     * @param accountNo 结算账户账号。
     * @param subjectIdentifier 企业业务主体识别代码。
     *
     * @return 返回引用数量。
     */
    int countAccountReferences(
        @Param("accountNo") String accountNo,
        @Param("subjectIdentifier") String subjectIdentifier
    );

    /**
     * 统计指定结算账户号直接关联的在途支付或追索清算业务数量。
     *
     * @param accountNo 银行结算账号。
     *
     * @return 返回直接引用数量。
     */
    int countSettlementAccountDirectReferences(@Param("accountNo") String accountNo);

    /**
     * 查询渠道下指定支付系统行号的机构参与者。
     *
     * @param channelCode 业务办理渠道代码。
     * @param systemBankCode 12 位支付系统行号。
     *
     * @return 返回机构参与者；没有时返回 null。
     */
    BranchParticipantRecord findBranchBySystemBankCode(
        @Param("channelCode") String channelCode,
        @Param("systemBankCode") String systemBankCode
    );

    /**
     * 新增企业附件信息。
     *
     * @param record 附件记录。
     */
    void insertAttachment(EnterpriseAttachmentRecord record);

    /**
     * 删除指定企业的全部附件信息，用于附件集合整体覆盖。
     *
     * @param enterpriseId 企业主键。
     *
     * @return 返回删除行数。
     */
    int deleteAttachmentsByEnterpriseId(@Param("enterpriseId") Long enterpriseId);

    /**
     * 查询指定企业的附件信息。
     *
     * @param enterpriseId 企业主键。
     *
     * @return 返回附件记录列表。
     */
    List<EnterpriseAttachmentRecord> findAttachmentsByEnterpriseId(
        @Param("enterpriseId") Long enterpriseId
    );
    /**
     * 从数据库读取`BranchRelations`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回mapstring结果列表；空集合表示查询成功但无匹配记录。
     */
    List<Map<String, Object>> findBranchRelations();

    /**
     * 从数据库读取`EnterpriseBySoc`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param socCode 社会统一信用代码。
     *
     * @return 返回匹配的 `EnterpriseCustomerRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    EnterpriseCustomerRecord findEnterpriseBySoc(
        @Param("channelCode") String channelCode,
        @Param("socCode") String socCode
    );
    /**
     * 从数据库读取企业标识，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param identifier 企业或参与主体的唯一识别代码。
     *
     * @return 返回匹配的 `EnterpriseCustomerRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    EnterpriseCustomerRecord findEnterpriseByIdentifier(
        @Param("channelCode") String channelCode,
        @Param("identifier") String identifier
    );
    /**
     * 从数据库读取`EnterpriseById`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `EnterpriseCustomerRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    EnterpriseCustomerRecord findEnterpriseById(@Param("id") Long id);

    /**
     * 按主键或业务键删除`deleteActiveManagementAccountsByEnterpriseId`关联数据。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param enterpriseId 企业业务标识。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int deleteActiveManagementAccountsByEnterpriseId(
        @Param("enterpriseId") Long enterpriseId
    );

    /**
     * 按主键或业务键删除`deleteSupplementsByEnterpriseId`关联数据。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param enterpriseId 企业业务标识。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int deleteSupplementsByEnterpriseId(@Param("enterpriseId") Long enterpriseId);

    /**
     * 按主键或业务键删除`deleteSettlementAccountsByEnterpriseId`关联数据。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param enterpriseId 企业业务标识。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int deleteSettlementAccountsByEnterpriseId(
        @Param("enterpriseId") Long enterpriseId
    );

    /**
     * 按主键或业务键删除`deleteTicketAccountsByEnterpriseId`关联数据。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param enterpriseId 企业业务标识。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int deleteTicketAccountsByEnterpriseId(@Param("enterpriseId") Long enterpriseId);

    /**
     * 按主键或业务键删除`deleteEnterpriseById`关联数据。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param enterpriseId 企业业务标识。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int deleteEnterpriseById(@Param("enterpriseId") Long enterpriseId);
    /**
     * 从数据库读取`EnterprisesBySoc`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param socCode 社会统一信用代码。
     *
     * @return 返回企业客户记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<EnterpriseCustomerRecord> findEnterprisesBySoc(
        @Param("socCode") String socCode
    );
    /**
     * 从数据库读取企业集合，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回企业客户记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<EnterpriseCustomerRecord> findEnterprises();

    /**
     * 从数据库读取`EnterprisePage`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param offset 分页查询的 SQL 行偏移量。
     * @param limit 查询结果最大返回条数。
     * @param channelCode 渠道代码筛选条件。
     * @param customerName 企业名称筛选条件。
     * @param socCode 统一社会信用代码筛选条件。
     * @param subjectIdentifier 业务主体识别码筛选条件。
     * @param ticketAccountNo 票据账户筛选条件。
     *
     * @return 返回企业客户记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<EnterpriseCustomerRecord> findEnterprisePage(
        @Param("offset") int offset,
        @Param("limit") int limit,
        @Param("channelCode") String channelCode,
        @Param("customerName") String customerName,
        @Param("socCode") String socCode,
        @Param("subjectIdentifier") String subjectIdentifier,
        @Param("ticketAccountNo") String ticketAccountNo
    );

    /**
     * 从数据库读取`EnterprisePage`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param channelCode 渠道代码筛选条件。
     * @param customerName 企业名称筛选条件。
     * @param socCode 统一社会信用代码筛选条件。
     * @param subjectIdentifier 业务主体识别码筛选条件。
     * @param ticketAccountNo 票据账户筛选条件。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    Long countEnterprisePage(
        @Param("channelCode") String channelCode,
        @Param("customerName") String customerName,
        @Param("socCode") String socCode,
        @Param("subjectIdentifier") String subjectIdentifier,
        @Param("ticketAccountNo") String ticketAccountNo
    );

    /**
     * 判断指定企业在当前筛选条件下是否存在。
     *
     * <p>实现要点：条件与企业分页查询使用同一段 `enterpriseSearchFilter`，只额外限制主键，
     * 用于从票据账户跳转时确认目标企业是否落在当前筛选结果中。
     *
     * @param enterpriseId 目标企业主键。
     * @param channelCode 渠道代码筛选条件。
     * @param customerName 企业名称筛选条件。
     * @param socCode 统一社会信用代码筛选条件。
     * @param subjectIdentifier 业务主体识别码筛选条件。
     * @param ticketAccountNo 票据账户筛选条件。
     *
     * @return 命中返回 1，否则返回 0。
     */
    long countEnterprisePageById(
        @Param("enterpriseId") Long enterpriseId,
        @Param("channelCode") String channelCode,
        @Param("customerName") String customerName,
        @Param("socCode") String socCode,
        @Param("subjectIdentifier") String subjectIdentifier,
        @Param("ticketAccountNo") String ticketAccountNo
    );

    /**
     * 统计当前筛选条件下排在目标企业之前的记录数。
     *
     * <p>实现要点：排序键与企业分页一致（渠道、企业名称、主键），用显式 OR 条件比较三元组，
     * 避免依赖数据库的元组比较语法；结果除以页大小即可得到目标企业所在页码。
     *
     * @param enterpriseId 目标企业主键。
     * @param channelCode 渠道代码筛选条件。
     * @param customerName 企业名称筛选条件。
     * @param socCode 统一社会信用代码筛选条件。
     * @param subjectIdentifier 业务主体识别码筛选条件。
     * @param ticketAccountNo 票据账户筛选条件。
     *
     * @return 目标企业之前的记录数。
     */
    long countEnterprisePageBefore(
        @Param("enterpriseId") Long enterpriseId,
        @Param("channelCode") String channelCode,
        @Param("customerName") String customerName,
        @Param("socCode") String socCode,
        @Param("subjectIdentifier") String subjectIdentifier,
        @Param("ticketAccountNo") String ticketAccountNo
    );

    /**
     * 按状态和筛选条件分页读取企业报备记录。
     *
     * @param offset 偏移量。
     * @param limit 每页条数。
     * @param channelCode 渠道代码筛选条件。
     * @param customerName 企业名称筛选条件。
     * @param socCode 统一社会信用代码筛选条件。
     * @param subjectIdentifier 业务主体识别码筛选条件。
     * @param ticketAccountNo 票据账户筛选条件。
     * @param customerStatus 企业状态筛选条件，为空时不限。
     * @return 返回企业客户记录列表。
     */
    List<EnterpriseCustomerRecord> findEnterprisePageFiltered(
        @Param("offset") int offset,
        @Param("limit") int limit,
        @Param("channelCode") String channelCode,
        @Param("customerName") String customerName,
        @Param("socCode") String socCode,
        @Param("subjectIdentifier") String subjectIdentifier,
        @Param("ticketAccountNo") String ticketAccountNo,
        @Param("customerStatus") String customerStatus
    );

    /**
     * 按状态和筛选条件统计企业报备总数。
     *
     * @param channelCode 渠道代码筛选条件。
     * @param customerName 企业名称筛选条件。
     * @param socCode 统一社会信用代码筛选条件。
     * @param subjectIdentifier 业务主体识别码筛选条件。
     * @param ticketAccountNo 票据账户筛选条件。
     * @param customerStatus 企业状态筛选条件，为空时不限。
     * @return 返回总数。
     */
    Long countEnterprisePageFiltered(
        @Param("channelCode") String channelCode,
        @Param("customerName") String customerName,
        @Param("socCode") String socCode,
        @Param("subjectIdentifier") String subjectIdentifier,
        @Param("ticketAccountNo") String ticketAccountNo,
        @Param("customerStatus") String customerStatus
    );

    /**
     * 判断指定企业在含状态筛选的条件下是否存在。
     *
     * @param enterpriseId 目标企业主键。
     * @param channelCode 渠道代码筛选条件。
     * @param customerName 企业名称筛选条件。
     * @param socCode 统一社会信用代码筛选条件。
     * @param subjectIdentifier 业务主体识别码筛选条件。
     * @param ticketAccountNo 票据账户筛选条件。
     * @param customerStatus 企业状态筛选条件，为空时不限。
     * @return 命中返回 1，否则返回 0。
     */
    long countEnterprisePageByIdFiltered(
        @Param("enterpriseId") Long enterpriseId,
        @Param("channelCode") String channelCode,
        @Param("customerName") String customerName,
        @Param("socCode") String socCode,
        @Param("subjectIdentifier") String subjectIdentifier,
        @Param("ticketAccountNo") String ticketAccountNo,
        @Param("customerStatus") String customerStatus
    );

    /**
     * 统计含状态筛选条件下排在目标企业之前的记录数。
     *
     * @param enterpriseId 目标企业主键。
     * @param channelCode 渠道代码筛选条件。
     * @param customerName 企业名称筛选条件。
     * @param socCode 统一社会信用代码筛选条件。
     * @param subjectIdentifier 业务主体识别码筛选条件。
     * @param ticketAccountNo 票据账户筛选条件。
     * @param customerStatus 企业状态筛选条件，为空时不限。
     * @return 目标企业之前的记录数。
     */
    long countEnterprisePageBeforeFiltered(
        @Param("enterpriseId") Long enterpriseId,
        @Param("channelCode") String channelCode,
        @Param("customerName") String customerName,
        @Param("socCode") String socCode,
        @Param("subjectIdentifier") String subjectIdentifier,
        @Param("ticketAccountNo") String ticketAccountNo,
        @Param("customerStatus") String customerStatus
    );

    /**
     * 按企业状态汇总当前筛选条件（不含状态条件本身）下的企业数量。
     *
     * @param channelCode 渠道代码筛选条件。
     * @param customerName 企业名称筛选条件。
     * @param socCode 统一社会信用代码筛选条件。
     * @param subjectIdentifier 业务主体识别码筛选条件。
     * @param ticketAccountNo 票据账户筛选条件。
     * @return 返回按状态分组的统计行列表。
     */
    List<Map<String, Object>> countEnterpriseStatusSummary(
        @Param("channelCode") String channelCode,
        @Param("customerName") String customerName,
        @Param("socCode") String socCode,
        @Param("subjectIdentifier") String subjectIdentifier,
        @Param("ticketAccountNo") String ticketAccountNo
    );

    /**
     * 从数据库读取`TicketAccountsByEnterpriseIds`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param enterpriseIds 待处理的enterpris集合。
     *
     * @return 返回企业ticket账户记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<EnterpriseTicketAccountRecord> findTicketAccountsByEnterpriseIds(
        @Param("enterpriseIds") List<Long> enterpriseIds
    );

    /**
     * 分页读取票据账户，并带出所属企业名称和社会信用代码。
     *
     * <p>实现要点：按渠道、账户号和企业名称做大小写不敏感模糊匹配，按主键倒序分页；
     * 企业名称来自 `sim_enterprise_customer` 联表，仅用于展示，不改变账户主键。
     *
     * @param offset 分页偏移量，按记录数计算。
     * @param limit 单页最大记录数。
     * @param channelCode 业务办理渠道筛选条件。
     * @param accountNo 票据账户号筛选条件。
     * @param enterpriseName 所属企业名称筛选条件。
     *
     * @return 返回当前页票据账户记录；空集合表示没有匹配记录。
     */
    List<EnterpriseTicketAccountRecord> findTicketAccountPage(
        @Param("offset") int offset,
        @Param("limit") int limit,
        @Param("channelCode") String channelCode,
        @Param("accountNo") String accountNo,
        @Param("enterpriseName") String enterpriseName
    );

    /**
     * 统计票据账户数量，条件与分页查询保持一致。
     *
     * <p>实现要点：只统计 `sim_enterprise_ticket_account` 并通过企业主表联表匹配企业名称，
     * 不修改账户状态。
     *
     * @param channelCode 业务办理渠道筛选条件。
     * @param accountNo 票据账户号筛选条件。
     * @param enterpriseName 所属企业名称筛选条件。
     *
     * @return 返回满足条件的票据账户总数。
     */
    long countTicketAccounts(
        @Param("channelCode") String channelCode,
        @Param("accountNo") String accountNo,
        @Param("enterpriseName") String enterpriseName
    );

    /**
     * 读取指定企业的全部结算账户，用于企业报备详情展示。
     *
     * <p>实现要点：只按企业主键过滤并按账户主键排序，不做分页；企业详情一次返回全部账户。
     *
     * @param enterpriseId 企业业务标识。
     *
     * @return 返回企业结算账户记录结果列表；空集合表示该企业暂无结算账户。
     */
    List<EnterpriseSettlementAccountRecord> findSettlementAccountsByEnterpriseId(
        @Param("enterpriseId") Long enterpriseId
    );

    /**
     * 从数据库读取`RecentSettlementAccounts`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param limit 查询结果最大返回条数。
     *
     * @return 返回企业结算账户记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<EnterpriseSettlementAccountRecord> findRecentSettlementAccounts(
        @Param("limit") int limit
    );

    /**
     * 分页读取企业结算账户，并映射为声明的领域记录。
     *
     * <p>实现要点：按结算账户主键倒序返回指定区间，调用方同时通过计数方法取得总数。
     *
     * @param offset 分页查询的 SQL 行偏移量。
     * @param limit 查询结果最大返回条数。
     * @param channelCode 渠道代码筛选条件。
     * @param accountNo 结算账号筛选条件。
     * @param accountName 账号名称筛选条件。
     *
     * @return 返回企业结算账户记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<EnterpriseSettlementAccountRecord> findSettlementAccountPage(
        @Param("offset") int offset,
        @Param("limit") int limit,
        @Param("channelCode") String channelCode,
        @Param("accountNo") String accountNo,
        @Param("accountName") String accountName
    );

    /**
     * 统计全部企业结算账户数量。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；计数 SQL 在本项目映射文件中执行。
     *
     * @param channelCode 渠道代码筛选条件。
     * @param accountNo 结算账号筛选条件。
     * @param accountName 账号名称筛选条件。
     *
     * @return 返回企业结算账户总数。
     */
    Long countSettlementAccounts(
        @Param("channelCode") String channelCode,
        @Param("accountNo") String accountNo,
        @Param("accountName") String accountName
    );

    /**
     * 从数据库读取全部主动结算账户集合，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    Long countAllActiveSettlementAccounts();

    /**
     * 从数据库读取`Channels`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    Long countChannels();

    /**
     * 从数据库读取`Branches`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    Long countBranches();

    /**
     * 从数据库读取`Traders`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    Long countTraders();
    /**
     * 向数据库写入企业记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertEnterprise(EnterpriseCustomerRecord record);
    /**
     * 按 SQL 条件更新企业字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updateEnterprise(EnterpriseCustomerRecord record);

    /**
     * 从数据库读取`TicketAccount`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param accountNo 结算或票据账户号码。
     *
     * @return 返回匹配的 `EnterpriseTicketAccountRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    EnterpriseTicketAccountRecord findTicketAccount(
        @Param("channelCode") String channelCode,
        @Param("accountNo") String accountNo
    );
    /**
     * 从数据库读取`TicketAccounts`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回企业ticket账户记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<EnterpriseTicketAccountRecord> findTicketAccounts();
    /**
     * 向数据库写入`TicketAccount`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertTicketAccount(EnterpriseTicketAccountRecord record);
    /**
     * 按 SQL 条件更新`TicketAccount`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     * @param expectedStatus expected状态码。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updateTicketAccount(
        @Param("record") EnterpriseTicketAccountRecord record,
        @Param("expectedStatus") String expectedStatus
    );
    /**
     * 从数据库读取`ActiveTicketAccounts`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param enterpriseId 企业业务标识。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    int countActiveTicketAccounts(@Param("enterpriseId") Long enterpriseId);

    /**
     * 从数据库读取结算账户，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param accountNo 结算或票据账户号码。
     * @param openBankId openbank业务标识。
     *
     * @return 返回匹配的 `EnterpriseSettlementAccountRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    EnterpriseSettlementAccountRecord findSettlementAccount(
        @Param("accountNo") String accountNo,
        @Param("openBankId") String openBankId
    );
    /**
     * 从数据库读取主动结算账户企业，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param enterpriseId 企业业务标识。
     * @param channelCode CPES 参与机构渠道代码。
     *
     * @return 返回匹配的 `EnterpriseSettlementAccountRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    EnterpriseSettlementAccountRecord findActiveSettlementAccountByEnterprise(
        @Param("enterpriseId") Long enterpriseId,
        @Param("channelCode") String channelCode
    );
    /**
     * 从数据库读取结算账户集合，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回企业结算账户记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<EnterpriseSettlementAccountRecord> findSettlementAccounts();
    /**
     * 向数据库写入结算账户记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertSettlementAccount(EnterpriseSettlementAccountRecord record);
    /**
     * 按 SQL 条件更新结算账户字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updateSettlementAccount(EnterpriseSettlementAccountRecord record);
    /**
     * 按 SQL 条件更新结算状态字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param effectiveTo effective至业务日期。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updateSettlementStatus(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("effectiveTo") LocalDate effectiveTo
    );
    /**
     * 从数据库读取主动结算账户集合，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param enterpriseId 企业业务标识。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    int countActiveSettlementAccounts(@Param("enterpriseId") Long enterpriseId);
    /**
     * 从数据库读取`ActiveBackupClearingAccounts`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param enterpriseId 企业业务标识。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    int countActiveBackupClearingAccounts(@Param("enterpriseId") Long enterpriseId);

    /**
     * 从数据库读取`LatestSupplement`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param enterpriseId 企业业务标识。
     * @param itemCode 明细代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回匹配的 `EnterpriseSupplementRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    EnterpriseSupplementRecord findLatestSupplement(
        @Param("enterpriseId") Long enterpriseId,
        @Param("itemCode") String itemCode
    );
    /**
     * 从数据库读取`SupplementForChannel`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param enterpriseId 企业业务标识。
     * @param channelCode CPES 参与机构渠道代码。
     * @param itemCode 明细代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回匹配的 `EnterpriseSupplementRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    EnterpriseSupplementRecord findSupplementForChannel(
        @Param("enterpriseId") Long enterpriseId,
        @Param("channelCode") String channelCode,
        @Param("itemCode") String itemCode
    );
    /**
     * 从数据库读取`Supplements`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回企业supplement记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<EnterpriseSupplementRecord> findSupplements();

    /**
     * 按统一社会信用代码和事项代码查询企业在全部渠道的补充登记记录。
     *
     * @param socCode 统一社会信用代码。
     * @param itemCode 补充登记事项代码。
     *
     * @return 返回各渠道补充登记记录列表。
     */
    List<EnterpriseSupplementRecord> findSupplementsBySocAndItem(
        @Param("socCode") String socCode,
        @Param("itemCode") String itemCode
    );

    /**
     * 按企业主键查询其补充登记记录。
     *
     * @param enterpriseId 企业主键。
     *
     * @return 返回补充登记记录列表。
     */
    List<EnterpriseSupplementRecord> findSupplementsByEnterpriseId(
        @Param("enterpriseId") Long enterpriseId
    );
    /**
     * 向数据库写入`Supplement`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertSupplement(EnterpriseSupplementRecord record);
    /**
     * 按 SQL 条件更新`Supplement`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updateSupplement(EnterpriseSupplementRecord record);
    /**
     * 从数据库读取`SignedChannels`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param enterpriseId 企业业务标识。
     * @param itemCode 明细代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    int countSignedChannels(
        @Param("enterpriseId") Long enterpriseId,
        @Param("itemCode") String itemCode
    );
    /**
     * 从数据库读取`SignedChannelsBySoc`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param socCode 社会统一信用代码。
     * @param itemCode 明细代码字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    int countSignedChannelsBySoc(
        @Param("socCode") String socCode,
        @Param("itemCode") String itemCode
    );

    /**
     * 从数据库读取主动管理账户，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param distributionType distribution类型代码。
     * @param accountNo 结算或票据账户号码。
     *
     * @return 返回匹配的 `ActiveManagementAccountRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    ActiveManagementAccountRecord findActiveManagementAccount(
        @Param("channelCode") String channelCode,
        @Param("distributionType") String distributionType,
        @Param("accountNo") String accountNo
    );
    /**
     * 从数据库读取主动管理账户集合，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回主动管理账户记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<ActiveManagementAccountRecord> findActiveManagementAccounts();

    /**
     * 按企业主键查询其主动管理账户记录。
     *
     * @param enterpriseId 企业主键。
     *
     * @return 返回主动管理账户列表。
     */
    List<ActiveManagementAccountRecord> findActiveManagementAccountsByEnterpriseId(
        @Param("enterpriseId") Long enterpriseId
    );
    /**
     * 向数据库写入主动管理账户记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertActiveManagementAccount(ActiveManagementAccountRecord record);
    /**
     * 按 SQL 条件更新主动管理账户字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updateActiveManagementAccount(ActiveManagementAccountRecord record);
    /**
     * 从数据库读取主动管理账户集合，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param enterpriseId 企业业务标识。
     * @param managementAccountType 管理账户类型代码。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    int countActiveManagementAccounts(
        @Param("enterpriseId") Long enterpriseId,
        @Param("managementAccountType") String managementAccountType
    );
    /**
     * 从数据库读取`OpenManagementAccounts`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param enterpriseId 企业业务标识。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    int countOpenManagementAccounts(@Param("enterpriseId") Long enterpriseId);

    /**
     * 向数据库写入事件记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertEvent(BusinessEntityEventRecord record);
    /**
     * 从数据库读取`Events`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param limit 查询结果最大返回条数。
     *
     * @return 返回业务实体事件记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<BusinessEntityEventRecord> findEvents(@Param("limit") int limit);

    /**
     * 查询指定渠道最近一次 MEM001 主数据变更。
     *
     * <p>实现要点：精确匹配渠道实体与报文类型，按记录时间倒序取首条。
     *
     * @param channelCode 六位业务办理渠道代码。
     * @return 最近变更事件，无来源记录时返回空。
     */
    BusinessEntityEventRecord findLatestChannelChange(@Param("channelCode") String channelCode);

    /**
     * 读取主数据变更事件中出现过的报文编号，供前端报文编号下拉选择。
     *
     * <p>实现要点：只查询变更事件表并去重排序，返回的编号天然限定在报备相关
     * 报文范围内，不会包含票据业务报文。
     *
     * @return 返回报备相关报文编号列表；空集合表示暂无事件。
     */
    List<String> findEventMessageCodes();

    /**
     * 按渠道、业务对象、主数据标识、报文编号和变更类型统计主数据事件。
     *
     * <p>实现要点：Mapper SQL 对五个条件执行组合过滤，空条件不参与 SQL；
     * 渠道既匹配独立渠道事件，也匹配 `渠道:业务键` 形式的主体事件。
     *
     * @param channelCode 限定独立渠道或 `渠道:业务键` 主数据事件的渠道代码。
     * @param entityType 业务对象类型。
     * @param entityKey 主数据业务标识。
     * @param messageCode 参与模糊匹配的报文编号。
     * @param eventType 参与模糊匹配的变更类型。
     *
     * @return 返回符合条件的事件总数。
     */
    long countEventPage(
        @Param("channelCode") String channelCode,
        @Param("entityType") String entityType,
        @Param("entityKey") String entityKey,
        @Param("messageCode") String messageCode,
        @Param("eventType") String eventType
    );

    /**
     * 分页读取主数据事件，并保持最新事件优先。
     *
     * <p>实现要点：分页查询和计数使用同一组过滤条件，结果按事件主键倒序后
     * 使用 OFFSET/FETCH 分页，供历史标签独立展示。
     *
     * @param offset SQL 偏移量。
     * @param limit 每页记录数。
     * @param channelCode 限定独立渠道或 `渠道:业务键` 主数据事件的渠道代码。
     * @param entityType 业务对象类型。
     * @param entityKey 主数据业务标识。
     * @param messageCode 参与模糊匹配的报文编号。
     * @param eventType 参与模糊匹配的变更类型。
     *
     * @return 返回当前页事件记录。
     */
    List<BusinessEntityEventRecord> findEventPage(
        @Param("offset") int offset,
        @Param("limit") int limit,
        @Param("channelCode") String channelCode,
        @Param("entityType") String entityType,
        @Param("entityKey") String entityKey,
        @Param("messageCode") String messageCode,
        @Param("eventType") String eventType
    );

    /**
     * 从数据库读取`UnsettledBillsForEnterprise`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param channelCode CPES 参与机构渠道代码。
     * @param socCode 社会统一信用代码。
     * @param subjectIdentifier 主体相关主体识别代码。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    int countUnsettledBillsForEnterprise(
        @Param("channelCode") String channelCode,
        @Param("socCode") String socCode,
        @Param("subjectIdentifier") String subjectIdentifier
    );
    /**
     * 从数据库读取`ActiveRepurchaseDiscounts`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param subjectIdentifier 主体相关主体识别代码。
     *
     * @return 返回计算得到的数量、序号或汇总值。
     */
    int countActiveRepurchaseDiscounts(
        @Param("subjectIdentifier") String subjectIdentifier
    );

    /**
     * 向数据库写入`CreditQueryRequest`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertCreditQueryRequest(Map<String, Object> record);
    /**
     * 向数据库写入`CreditQueryResult`记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertCreditQueryResult(Map<String, Object> record);
    /**
     * 按 SQL 条件更新`LastCreditQueryResponse`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param requestId 请求业务标识。
     * @param messageInstanceId 报文instance业务标识。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updateLastCreditQueryResponse(
        @Param("requestId") Long requestId,
        @Param("messageInstanceId") Long messageInstanceId
    );
    /**
     * 从数据库读取`CreditQueries`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回mapstring结果列表；空集合表示查询成功但无匹配记录。
     */
    List<Map<String, Object>> findCreditQueries();

    /**
     * 完成授信快照对应的 MyBatis SQL 映射，并返回查询或更新的结果。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param criteria 包含查询条件的业务参数映射，键名必须与 MyBatis SQL 占位符一致。
     *
     * @return 返回 `Map<String, Object>` 类型的处理结果。
     */
    Map<String, Object> buildCreditSnapshot(Map<String, Object> criteria);
}
