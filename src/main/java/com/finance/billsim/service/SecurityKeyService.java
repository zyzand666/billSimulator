package com.finance.billsim.service;

import com.finance.billsim.domain.SecurityKeyRecord;
import com.finance.billsim.persistence.mapper.SecurityKeyMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * PKM.001/PKM.003 的密钥登记状态维护。
 *
 * <p><b>职责契约：</b>业务边界：只维护公钥交付、渠道登记、版本和状态，不执行 SM2/SM4
 * 加解密、不验签、不保存私钥。
 * <p><b>结构说明：</b>核心协作者为 `SecurityKeyMapper` 和统一时钟；主要入口包括
 * `recordSystemDelivery`、`hasSystemDelivery`、`registerChannelKey`。
 * <p><b>关键不变量：</b>`PKM.003` 前必须有 `SYSTEM_DELIVERY`；同一渠道同一时刻只有一条
 * `CHANNEL/ACTIVE`；相同公钥重复登记不产生新版本。
 */
@Service
public class SecurityKeyService {
    public static final String TYPE_SYSTEM_DELIVERY = "SYSTEM_DELIVERY";
    public static final String TYPE_CHANNEL = "CHANNEL";
    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_ARCHIVED = "ARCHIVED";

    private final SecurityKeyMapper securityKeyMapper;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;
    private final ConcurrentHashMap<String, Object> memberLocks =
        new ConcurrentHashMap<String, Object>();

    /**
     * 构造密钥登记服务并保存持久化和时钟协作者（供单元测试直接构造）。
     *
     * <p>实现要点：构造器不访问数据库，也不生成任何密钥。
     *
     * @param securityKeyMapper 安全公钥持久化接口。
     * @param clock 统一业务时钟，测试可注入固定时间。
     */
    public SecurityKeyService(SecurityKeyMapper securityKeyMapper, Clock clock) {
        this(securityKeyMapper, clock, null);
    }

    /**
     * 构造密钥登记服务并装配事务模板，保证渠道级锁严格包裹在事务边界之外。
     *
     * <p>实现要点：避免 `@Transactional + synchronized` 在事务提交前释放锁导致 `MAX(key_version)+1`
     * 并发撞唯一键。
     *
     * @param securityKeyMapper 安全公钥持久化接口。
     * @param clock 统一业务时钟。
     * @param transactionManager Spring 事务管理器；单测可为 null。
     */
    @Autowired
    public SecurityKeyService(
        SecurityKeyMapper securityKeyMapper,
        Clock clock,
        PlatformTransactionManager transactionManager
    ) {
        this.securityKeyMapper = securityKeyMapper;
        this.clock = clock;
        this.transactionTemplate = transactionManager == null
            ? null
            : new TransactionTemplate(transactionManager);
    }

    /**
     * 记录一次系统加密公钥交付。
     *
     * <p>实现要点：首次交付插入版本 1；重复交付只刷新来源报文和交付时间，不改变公钥和版本；
     * 按渠道代码在事务外加锁，确保版本号递增提交可见后再释放锁。
     *
     * @param memberId 业务办理渠道代码。
     * @param publicKey 系统加密公钥占位值。
     * @param requestMessageId 来源 PKM.001 报文标识。
     * @param responseMessageId 携带系统公钥的 PKM.002 报文标识。
     */
    public void recordSystemDelivery(
        String memberId,
        String publicKey,
        String requestMessageId,
        String responseMessageId
    ) {
        String normalizedPublicKey = normalizeKeyValue(publicKey);
        synchronized (lockFor(memberId)) {
            runInTransaction(() -> {
                LocalDateTime now = LocalDateTime.now(clock);
                SecurityKeyRecord active = securityKeyMapper.findActive(
                    memberId,
                    TYPE_SYSTEM_DELIVERY
                );
                if (active != null && active.getKeyValue() != null
                    && active.getKeyValue().equalsIgnoreCase(normalizedPublicKey)) {
                    securityKeyMapper.updateDelivery(active.getId(), requestMessageId, responseMessageId, now);
                    return;
                }
                if (active != null) {
                    securityKeyMapper.archiveActive(memberId, TYPE_SYSTEM_DELIVERY);
                }
                Integer maxVersion = securityKeyMapper.findMaxVersion(memberId, TYPE_SYSTEM_DELIVERY);
                SecurityKeyRecord record = new SecurityKeyRecord();
                record.setMemberId(memberId);
                record.setKeyType(TYPE_SYSTEM_DELIVERY);
                record.setKeyVersion((maxVersion == null ? 0 : maxVersion) + 1);
                record.setKeyValue(normalizedPublicKey);
                record.setKeyStatus(STATUS_ACTIVE);
                record.setRequestMessageId(requestMessageId);
                record.setResponseMessageId(responseMessageId);
                record.setRegisteredAt(now);
                securityKeyMapper.insert(record);
            });
        }
    }

    /**
     * 记录一次票交所主动下发（PKM.004.001）的系统加密公钥更新或点对点补发。
     *
     * <p>实现要点：若渠道当前 `SYSTEM_DELIVERY/ACTIVE` 已持有相同公钥，则只刷新
     * `response_message_id` 与交付时间并保留原 `PKM.001` 请求关联；若公钥已轮换变化或渠道尚无记录，
     * 则归档旧版本并写入新版本（`request_message_id` 置空、`response_message_id` 指向本次 PKM.004）。
     *
     * @param memberId 6 位业务办理渠道代码。
     * @param publicKey 本次 PKM.004.001 下发的系统加密公钥标准 DER HEX。
     * @param pkm004MessageId 本次 PKM.004.001 下行报文标识。
     *
     * @return 写入新版本返回 true，相同公钥补发刷新返回 false。
     */
    public boolean recordSystemKeyUpdate(
        String memberId,
        String publicKey,
        String pkm004MessageId
    ) {
        String normalizedPublicKey = normalizeKeyValue(publicKey);
        synchronized (lockFor(memberId)) {
            return executeInTransaction(() -> {
                LocalDateTime now = LocalDateTime.now(clock);
                SecurityKeyRecord active = securityKeyMapper.findActive(
                    memberId,
                    TYPE_SYSTEM_DELIVERY
                );
                if (active != null && active.getKeyValue() != null
                    && active.getKeyValue().equalsIgnoreCase(normalizedPublicKey)) {
                    securityKeyMapper.updateResponseOnly(active.getId(), pkm004MessageId, now);
                    return false;
                }
                if (active != null) {
                    securityKeyMapper.archiveActive(memberId, TYPE_SYSTEM_DELIVERY);
                }
                Integer maxVersion = securityKeyMapper.findMaxVersion(memberId, TYPE_SYSTEM_DELIVERY);
                SecurityKeyRecord record = new SecurityKeyRecord();
                record.setMemberId(memberId);
                record.setKeyType(TYPE_SYSTEM_DELIVERY);
                record.setKeyVersion((maxVersion == null ? 0 : maxVersion) + 1);
                record.setKeyValue(normalizedPublicKey);
                record.setKeyStatus(STATUS_ACTIVE);
                record.setRequestMessageId(null);
                record.setResponseMessageId(pkm004MessageId);
                record.setRegisteredAt(now);
                securityKeyMapper.insert(record);
                return true;
            });
        }
    }

    /**
     * 查询所有已完成系统加密公钥交付（存在 `SYSTEM_DELIVERY/ACTIVE`）的渠道代码清单。
     *
     * @return 升序排列的 6 位渠道代码列表。
     */
    public List<String> activeSystemDeliveryMembers() {
        return securityKeyMapper.findActiveMemberIdsByType(TYPE_SYSTEM_DELIVERY);
    }

    /**
     * 判断指定渠道是否已完成系统公钥申请。
     *
     * <p>实现要点：只要存在 `SYSTEM_DELIVERY/ACTIVE` 即视为已完成。
     *
     * @param memberId 业务办理渠道代码。
     *
     * @return 已完成返回 true。
     */
    public boolean hasSystemDelivery(String memberId) {
        return securityKeyMapper.findActive(memberId, TYPE_SYSTEM_DELIVERY) != null;
    }

    /**
     * 判断指定渠道是否已登记生效的加密公钥。
     *
     * <p>实现要点：只查询 `CHANNEL/ACTIVE` 行，不判断系统公钥是否交付；供 PKM 登记门禁使用。
     *
     * @param memberId 业务办理渠道代码。
     *
     * @return 已登记返回 true。
     */
    public boolean hasChannelKey(String memberId) {
        return securityKeyMapper.findActive(memberId, TYPE_CHANNEL) != null;
    }

    /**
     * 登记渠道加密公钥。
     *
     * <p>实现要点：相同公钥重复登记返回 false 且不新增版本；不同公钥先归档当前版本，
     * 再写入最大版本加一的新记录。
     *
     * <p>失败语义：未完成系统公钥交付时抛出 `PKM_SYSTEM_KEY_NOT_DELIVERED`。
     *
     * @param memberId 业务办理渠道代码。
     * @param publicKey 渠道加密公钥。
     * @param requestMessageId 来源 PKM.003 报文标识。
     * @param responseMessageId 通用业务确认报文标识。
     *
     * @return 新增版本返回 true，幂等命中返回 false。
     */
    public boolean registerChannelKey(
        String memberId,
        String publicKey,
        String requestMessageId,
        String responseMessageId
    ) {
        String normalizedPublicKey = normalizeKeyValue(publicKey);
        synchronized (lockFor(memberId)) {
            return executeInTransaction(() -> {
                if (!hasSystemDelivery(memberId)) {
                    throw new BusinessValidationException(
                        "PKM_SYSTEM_KEY_NOT_DELIVERED",
                        "渠道尚未完成票据业务系统加密公钥申请"
                    );
                }
                SecurityKeyRecord active = securityKeyMapper.findActive(
                    memberId,
                    TYPE_CHANNEL
                );
                if (active != null && active.getKeyValue() != null
                    && active.getKeyValue().equalsIgnoreCase(normalizedPublicKey)) {
                    securityKeyMapper.updateDelivery(
                        active.getId(),
                        requestMessageId,
                        responseMessageId,
                        LocalDateTime.now(clock)
                    );
                    return false;
                }
                if (active != null) {
                    securityKeyMapper.archiveActive(memberId, TYPE_CHANNEL);
                }
                Integer maxVersion = securityKeyMapper.findMaxVersion(memberId, TYPE_CHANNEL);
                SecurityKeyRecord record = new SecurityKeyRecord();
                record.setMemberId(memberId);
                record.setKeyType(TYPE_CHANNEL);
                record.setKeyVersion((maxVersion == null ? 0 : maxVersion) + 1);
                record.setKeyValue(normalizedPublicKey);
                record.setKeyStatus(STATUS_ACTIVE);
                record.setRequestMessageId(requestMessageId);
                record.setResponseMessageId(responseMessageId);
                record.setRegisteredAt(LocalDateTime.now(clock));
                securityKeyMapper.insert(record);
                return true;
            });
        }
    }

    private String normalizeKeyValue(String publicKey) {
        return publicKey == null ? null : publicKey.trim().toUpperCase(Locale.ROOT);
    }

    /**
     * 返回指定渠道的进程内互斥锁，避免不同渠道之间互相串行。
     *
     * @param memberId 渠道代码。
     *
     * @return 锁对象。
     */
    private Object lockFor(String memberId) {
        String key = memberId == null ? "" : memberId;
        return memberLocks.computeIfAbsent(key, ignored -> new Object());
    }

    /**
     * 在事务模板可用时以事务方式执行无返回值操作。
     *
     * @param action 数据库操作。
     */
    private void runInTransaction(Runnable action) {
        if (transactionTemplate == null) {
            action.run();
            return;
        }
        transactionTemplate.executeWithoutResult(status -> action.run());
    }

    /**
     * 在事务模板可用时以事务方式执行带返回值操作。
     *
     * @param supplier 数据库操作。
     * @param <T> 返回值类型。
     *
     * @return 操作结果。
     */
    private <T> T executeInTransaction(java.util.function.Supplier<T> supplier) {
        if (transactionTemplate == null) {
            return supplier.get();
        }
        return transactionTemplate.execute(status -> supplier.get());
    }

    /**
     * 查询指定渠道当前的渠道加密公钥。
     *
     * <p>实现要点：只返回 `CHANNEL/ACTIVE` 记录，供页面或后续下行使用。
     *
     * @param memberId 业务办理渠道代码。
     *
     * @return 当前渠道公钥记录；不存在时返回 null。
     */
    public SecurityKeyRecord activeChannelKey(String memberId) {
        return securityKeyMapper.findActive(memberId, TYPE_CHANNEL);
    }
}
