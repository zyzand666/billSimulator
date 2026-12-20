package com.finance.billsim.service;

import com.finance.billsim.domain.ChannelCertificateRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.persistence.mapper.ChannelCertificateMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * CCM.013.002 渠道数字证书绑定注册表。
 *
 * <p><b>职责契约：</b>业务边界：本类按验签通过的证书信息维护每个渠道的当前生效证书和历史记录，
 * 实现 CC00 新增/更换和 CC02 撤销；不解析 PKCS#7、不生成报文，也不生成 CIM.001.002。
 * <p><b>结构说明：</b>核心协作者为证书 Mapper、主键序列和统一时钟；入口为 {@code bind}、
 * {@code revoke}、{@code findActive} 和 {@code findAll}。绑定和撤销都关联触发报文实例，
 * 便于从页面和报文查询回溯。
 * <p><b>关键不变量：</b>同一渠道最多一行 `ACTIVE`；重复上送同一张证书必须幂等；
 * 撤销必须针对当前生效证书；绑定、撤销和报文状态必须同事务提交；状态行按 `version_no`
 * 乐观锁更新，冲突时整个入站事务回滚。
 */
@Service
public class ChannelCertificateService {
    private static final String ACTIVE = "ACTIVE";
    private static final String REPLACED = "REPLACED";
    private static final String REVOKED = "REVOKED";
    private static final String CC00 = "CC00";
    private static final String CC02 = "CC02";
    private static final String CERTIFICATE_SEQUENCE = "CHANNEL_CERTIFICATE";

    private final ChannelCertificateMapper certificateMapper;
    private final SequenceSource sequenceSource;
    private final Clock clock;

    /**
     * 构造渠道证书注册表服务并保存运行期协作者。
     *
     * <p>实现要点：只保存依赖引用，构造过程不读取数据库、不生成证书。
     *
     * @param certificateMapper 渠道证书持久化接口。
     * @param sequenceSource 证书主键序列来源。
     * @param clock 统一业务时钟。
     */
    public ChannelCertificateService(
        ChannelCertificateMapper certificateMapper,
        SequenceSource sequenceSource,
        Clock clock
    ) {
        this.certificateMapper = certificateMapper;
        this.sequenceSource = sequenceSource;
        this.clock = clock;
    }

    /**
     * 查询渠道当前生效的数字证书。
     *
     * <p>实现要点：直接读取 `ACTIVE` 行；没有绑定时返回空，页面按“未绑定”展示。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 返回当前生效证书；没有绑定时返回 `null`。
     */
    public ChannelCertificateRecord findActive(String channelCode) {
        if (channelCode == null || !channelCode.matches("[0-9]{6}")) {
            return null;
        }
        return certificateMapper.findActiveByChannel(channelCode);
    }

    /**
     * 查询指定渠道的全部证书历史。
     *
     * <p>实现要点：按更新时间倒序返回；用于页面核对替换和撤销记录。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 返回该渠道的证书历史；没有记录时返回空集合。
     */
    public List<ChannelCertificateRecord> findByChannel(String channelCode) {
        return certificateMapper.findByChannel(channelCode);
    }

    /**
     * 查询全部渠道证书历史。
     *
     * <p>实现要点：按渠道代码和更新时间排序；页面按渠道合并名称后展示。
     *
     * @return 返回全部证书行；没有记录时返回空集合。
     */
    public List<ChannelCertificateRecord> findAll() {
        return certificateMapper.findAll();
    }

    /**
     * 登记一张新证书，或把同一张证书重新置为生效。
     *
     * <p>实现要点：先锁定当前生效行；指纹相同视为幂等重复上送，直接返回现有记录；
     * 指纹不同时把旧行标记 `REPLACED` 并清理 `active_channel_code`，再按指纹查找历史行，
     * 存在则重新激活、不存在则新增。所有更新都必须命中 1 行，否则按并发冲突回滚。
     *
     * <p>失败语义：渠道代码非法、证书信息缺失或状态行版本冲突时抛出
     * BusinessValidationException，由调用方回滚入站报文和确认报文。
     *
     * @param channelCode 6 位业务办理渠道代码。
     * @param certificate 验签通过的证书信息。
     * @param source 触发绑定的上行 CCM013 报文实例。
     *
     * @return 返回当前生效的证书记录。
     */
    @Transactional(noRollbackFor = BusinessValidationException.class)
    public ChannelCertificateRecord bind(
        String channelCode,
        Ccm013CertificateInfo certificate,
        MessageRecord source
    ) {
        requireChannel(channelCode);
        requireCertificate(certificate);
        if (source == null) {
            throw new BusinessValidationException(
                "CERTIFICATE_MESSAGE_MISSING",
                "证书绑定报文不存在，无法登记渠道证书"
            );
        }
        lockChannelForTransaction(channelCode);
        ChannelCertificateRecord current =
            certificateMapper.lockActiveByChannel(channelCode);
        if (current != null
            && certificate.getFingerprint().equals(
                current.getCertificateFingerprint()
            )) {
            return current;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (current != null) {
            current.setCertificateStatus(REPLACED);
            current.setActiveChannelCode(null);
            current.setUpdatedAt(now);
            if (certificateMapper.update(current) != 1) {
                throw new BusinessValidationException(
                    "CERTIFICATE_CONCURRENT_UPDATE",
                    "渠道证书已被其他请求替换，请稍后重试"
                );
            }
        }
        ChannelCertificateRecord existing =
            certificateMapper.findByChannelAndFingerprint(
                channelCode,
                certificate.getFingerprint()
            );
        if (existing != null) {
            existing.setCertificateStatus(ACTIVE);
            existing.setChangeType(CC00);
            existing.setActiveChannelCode(channelCode);
            existing.setBoundMessageInstanceId(source.getId());
            existing.setBoundMessageId(source.getMessageId());
            existing.setBoundAt(now);
            existing.setRevokedMessageInstanceId(null);
            existing.setRevokedMessageId(null);
            existing.setRevokedAt(null);
            existing.setUpdatedAt(now);
            if (certificateMapper.update(existing) != 1) {
                throw new BusinessValidationException(
                    "CERTIFICATE_CONCURRENT_UPDATE",
                    "渠道证书已被其他请求修改，请稍后重试"
                );
            }
            return existing;
        }
        ChannelCertificateRecord record = newRecord(
            channelCode,
            certificate,
            source,
            now
        );
        try {
            certificateMapper.insert(record);
        } catch (org.springframework.dao.DuplicateKeyException conflict) {
            throw new BusinessValidationException(
                "CERTIFICATE_CONCURRENT_UPDATE",
                "渠道证书已被其他请求绑定，请稍后重试"
            );
        }
        return record;
    }

    private final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.locks.ReentrantLock> channelLocks =
        new java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.locks.ReentrantLock>();

    /**
     * 在当前事务提交或回滚前按渠道串行化首次证书绑定，防止并发首次插入撞活跃唯一索引。
     *
     * @param channelCode 6 位渠道代码。
     */
    private void lockChannelForTransaction(String channelCode) {
        java.util.concurrent.locks.ReentrantLock lock = channelLocks.computeIfAbsent(
            channelCode,
            ignored -> new java.util.concurrent.locks.ReentrantLock()
        );
        lock.lock();
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        lock.unlock();
                    }
                }
            );
        } else {
            lock.unlock();
        }
    }

    /**
     * 撤销渠道当前生效的数字证书。
     *
     * <p>实现要点：锁定当前生效行，要求存在且指纹与签名证书一致；把状态改为 `REVOKED`，
     * 记录撤销报文和撤销时间，并清理 `active_channel_code`。撤销后该证书不能继续作为渠道
     * 当前证书使用，历史行仍可按指纹查询。
     *
     * <p>失败语义：没有生效证书、证书指纹不一致或版本冲突时抛出 BusinessValidationException。
     *
     * @param channelCode 6 位业务办理渠道代码。
     * @param certificate 验签通过的证书信息。
     * @param source 触发撤销的上行 CCM013 报文实例。
     *
     * @return 返回已撤销的证书记录。
     */
    @Transactional(noRollbackFor = BusinessValidationException.class)
    public ChannelCertificateRecord revoke(
        String channelCode,
        Ccm013CertificateInfo certificate,
        MessageRecord source
    ) {
        requireChannel(channelCode);
        requireCertificate(certificate);
        if (source == null) {
            throw new BusinessValidationException(
                "CERTIFICATE_MESSAGE_MISSING",
                "证书撤销报文不存在，无法撤销渠道证书"
            );
        }
        ChannelCertificateRecord current =
            certificateMapper.lockActiveByChannel(channelCode);
        if (current == null) {
            throw new BusinessValidationException(
                "CERTIFICATE_NOT_BOUND",
                "渠道没有生效中的数字证书，不能撤销"
            );
        }
        if (!certificate.getFingerprint().equals(
            current.getCertificateFingerprint()
        )) {
            throw new BusinessValidationException(
                "CERTIFICATE_REVOKE_MISMATCH",
                "撤销报文的签名证书与渠道当前生效证书不一致"
            );
        }
        LocalDateTime now = LocalDateTime.now(clock);
        current.setCertificateStatus(REVOKED);
        current.setChangeType(CC02);
        current.setActiveChannelCode(null);
        current.setRevokedMessageInstanceId(source.getId());
        current.setRevokedMessageId(source.getMessageId());
        current.setRevokedAt(now);
        current.setUpdatedAt(now);
        if (certificateMapper.update(current) != 1) {
            throw new BusinessValidationException(
                "CERTIFICATE_CONCURRENT_UPDATE",
                "渠道证书已被其他请求修改，请稍后重试"
            );
        }
        return current;
    }

    /**
     * 校验渠道代码格式。
     *
     * <p>实现要点：只接受 6 位数字，避免空值或非法代码进入注册表。
     *
     * @param channelCode 6 位业务办理渠道代码。
     */
    private void requireChannel(String channelCode) {
        if (channelCode == null || !channelCode.matches("[0-9]{6}")) {
            throw new BusinessValidationException(
                "CERTIFICATE_CHANNEL_INVALID",
                "数字证书渠道代码必须为 6 位数字"
            );
        }
    }

    /**
     * 校验证书公开信息完整。
     *
     * <p>实现要点：指纹、序列号、主题和公钥缺失时拒绝写入，避免注册表出现无法核对的空壳记录。
     *
     * @param certificate 验签通过的证书信息。
     */
    private void requireCertificate(Ccm013CertificateInfo certificate) {
        if (certificate == null
            || isBlank(certificate.getFingerprint())
            || isBlank(certificate.getSerialNumber())
            || isBlank(certificate.getSubject())
            || isBlank(certificate.getPublicKey())) {
            throw new BusinessValidationException(
                "CERTIFICATE_INFO_INVALID",
                "数字证书信息不完整，无法登记"
            );
        }
    }

    /**
     * 组装一条新的生效证书记录。
     *
     * <p>实现要点：主键通过独立序列分配；写入验签得到的主题、序列号、指纹、公钥和有效期，
     * 绑定报文证据取触发本次绑定的上行 CCM013；版本号从 0 开始。
     *
     * @param channelCode 6 位业务办理渠道代码。
     * @param certificate 验签通过的证书信息。
     * @param source 触发绑定的上行 CCM013 报文实例。
     * @param now 统一业务时间。
     *
     * @return 返回待插入的证书记录。
     */
    private ChannelCertificateRecord newRecord(
        String channelCode,
        Ccm013CertificateInfo certificate,
        MessageRecord source,
        LocalDateTime now
    ) {
        ChannelCertificateRecord record = new ChannelCertificateRecord();
        record.setId(sequenceSource.next(CERTIFICATE_SEQUENCE));
        record.setChannelCode(channelCode);
        record.setCertificateStatus(ACTIVE);
        record.setChangeType(CC00);
        record.setCertificateSerial(certificate.getSerialNumber());
        record.setCertificateSubject(certificate.getSubject());
        record.setCertificateIssuer(certificate.getIssuer());
        record.setCertificateFingerprint(certificate.getFingerprint());
        record.setPublicKey(certificate.getPublicKey());
        record.setSignatureAlgorithm(certificate.getSignatureAlgorithm());
        record.setValidFrom(certificate.getValidFrom());
        record.setValidTo(certificate.getValidTo());
        record.setBoundMessageInstanceId(source.getId());
        record.setBoundMessageId(source.getMessageId());
        record.setBoundAt(now);
        record.setActiveChannelCode(channelCode);
        record.setVersionNo(0L);
        record.setCreatedAt(now);
        record.setUpdatedAt(now);
        return record;
    }

    /**
     * 判断字符串是否为空白。
     *
     * <p>实现要点：null、空串和仅含空格的字符串都视为空白。
     *
     * @param value 待判断字符串。
     *
     * @return 空白返回 true。
     */
    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
