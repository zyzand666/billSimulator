package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.SecurityKeyRecord;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 安全控制分册 PKM 公钥登记持久化契约。
 *
 * <p><b>职责契约：</b>持久化边界：只声明公钥版本、状态和来源报文的 SQL，不实现签名或加解密。
 * <p><b>结构说明：</b>方法覆盖查询当前有效密钥、查询最大版本、插入、归档旧版本和刷新系统密钥交付。
 * <p><b>关键不变量：</b>版本唯一约束由数据库兜底；调用方必须按受影响行数判断并发冲突。
 */
@Mapper
public interface SecurityKeyMapper {
    /**
     * 查询指定成员和密钥类型的当前有效记录。
     *
     * <p>实现要点：按版本倒序取第一条 `ACTIVE` 记录。
     *
     * @param memberId 业务办理渠道代码。
     * @param keyType 密钥类型：`SYSTEM_DELIVERY` 或 `CHANNEL`。
     *
     * @return 当前有效记录；不存在时返回 null。
     */
    SecurityKeyRecord findActive(
        @Param("memberId") String memberId,
        @Param("keyType") String keyType
    );

    /**
     * 查询全部公钥登记记录，供安全控制页面展示。
     *
     * <p>实现要点：按渠道、密钥类型和版本倒序返回，不返回私钥。
     *
     * @return 公钥登记记录列表。
     */
    List<SecurityKeyRecord> findAll();

    /**
     * 按渠道和密钥类型查询公钥历史版本（按版本倒序）。
     *
     * @param memberId 业务办理渠道代码。
     * @param keyType 密钥类型：`SYSTEM_DELIVERY` 或 `CHANNEL`。
     *
     * @return 匹配的公钥版本列表。
     */
    List<SecurityKeyRecord> findByMemberAndType(
        @Param("memberId") String memberId,
        @Param("keyType") String keyType
    );

    /**
     * 查询指定成员和密钥类型的最大版本号。
     *
     * <p>实现要点：没有记录时返回 0，供新版本号计算。
     *
     * @param memberId 业务办理渠道代码。
     * @param keyType 密钥类型：`SYSTEM_DELIVERY` 或 `CHANNEL`。
     *
     * @return 最大版本号；无记录返回 0。
     */
    Integer findMaxVersion(
        @Param("memberId") String memberId,
        @Param("keyType") String keyType
    );

    /**
     * 插入一条新的公钥记录。
     *
     * <p>实现要点：主键由数据库生成并回填到记录对象。
     *
     * @param record 待写入的公钥记录。
     *
     * @return 数据库受影响行数。
     */
    int insert(SecurityKeyRecord record);

    /**
     * 将指定成员和密钥类型的当前有效记录归档。
     *
     * <p>实现要点：只更新 `ACTIVE` 记录，避免覆盖已归档或撤销的记录。
     *
     * @param memberId 业务办理渠道代码。
     * @param keyType 密钥类型：`SYSTEM_DELIVERY` 或 `CHANNEL`。
     *
     * @return 数据库受影响行数。
     */
    int archiveActive(
        @Param("memberId") String memberId,
        @Param("keyType") String keyType
    );

    /**
     * 刷新公钥记录的请求/应答报文和登记时间。
     *
     * <p>实现要点：保留原公钥值，只更新追踪字段。
     *
     * @param id `sim_security_key` 表记录主键。
     * @param requestMessageId 触发请求报文标识。
     * @param responseMessageId 携带公钥的应答报文标识；无应答时可为空。
     * @param registeredAt 本次交付/登记时间。
     *
     * @return 数据库受影响行数。
     */
    int updateDelivery(
        @Param("id") Long id,
        @Param("requestMessageId") String requestMessageId,
        @Param("responseMessageId") String responseMessageId,
        @Param("registeredAt") LocalDateTime registeredAt
    );

    /**
     * 仅刷新公钥记录的应答/更新报文标识与交付时间，保留原请求报文标识。
     *
     * <p>实现要点：供 PKM.004.001 沿用当前系统公钥补发时更新最新下发报文号，避免抹除原 PKM.001 追溯。
     *
     * @param id `sim_security_key` 表记录主键。
     * @param responseMessageId 携带系统公钥的 PKM.004 下行报文标识。
     * @param registeredAt 本次补发时间。
     *
     * @return 数据库受影响行数。
     */
    int updateResponseOnly(
        @Param("id") Long id,
        @Param("responseMessageId") String responseMessageId,
        @Param("registeredAt") LocalDateTime registeredAt
    );

    /**
     * 查询指定密钥类型下存在 `ACTIVE` 记录的全部业务办理渠道代码（升序去重）。
     *
     * <p>实现要点：供 PKM.004.001 全市场广播后同步刷新已获取系统加密公钥的渠道交付版本。
     *
     * @param keyType 密钥类型：`SYSTEM_DELIVERY` 或 `CHANNEL`。
     *
     * @return 升序排列的 6 位渠道代码列表。
     */
    List<String> findActiveMemberIdsByType(@Param("keyType") String keyType);
}
