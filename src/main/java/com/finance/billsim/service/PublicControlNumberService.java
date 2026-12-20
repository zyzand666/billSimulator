package com.finance.billsim.service;

import com.finance.billsim.domain.PublicControlNumberRecord;
import com.finance.billsim.persistence.mapper.PublicControlNumberMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 公共控制 CCM.009/010 查询书号、查复书号当日唯一登记。
 *
 * <p><b>职责契约：</b>业务边界：本类只登记和查重渠道查询书号/查复书号，不解析查询内容、
 * 不生成报文、不决定转发路由；重复时抛业务校验异常，由查询处理服务转换为失败 CIM001。
 * <p><b>结构说明：</b>核心协作者为书号登记 Mapper、主键序列和统一时钟；入口为
 * `registerQuery` 和 `registerReply`。
 * <p><b>关键不变量：</b>同一渠道、类型、业务日期和书号只能登记一次；登记必须与查询/查复
 * 业务处理在同一事务内提交，业务失败时登记一起回滚。
 */
@Service
public class PublicControlNumberService {
    private static final String SEQUENCE = "PUBLIC_CONTROL_NUMBER";
    private static final String TYPE_QUERY = "QRY";
    private static final String TYPE_REPLY = "RSPN";

    private final PublicControlNumberMapper numberMapper;
    private final SequenceSource sequenceSource;
    private final Clock clock;

    /**
     * 构造书号登记服务并保存持久化、序列和时钟依赖。
     *
     * <p>实现要点：只保存依赖引用，构造过程不读取数据库。
     *
     * @param numberMapper 书号登记持久化接口。
     * @param sequenceSource 主键序列来源。
     * @param clock 统一业务时钟。
     */
    public PublicControlNumberService(
        PublicControlNumberMapper numberMapper,
        SequenceSource sequenceSource,
        Clock clock
    ) {
        this.numberMapper = numberMapper;
        this.sequenceSource = sequenceSource;
        this.clock = clock;
    }

    /**
     * 登记查询书号。
     *
     * <p>实现要点：按查询方渠道和查询日期登记 `QRY` 书号；重复抛
     * `QUERY_ID_DUPLICATE`，由调用方返回失败 CIM001。
     *
     * @param channelCode 查询方 6 位渠道代码。
     * @param queryDate 查询日期。
     * @param queryId 8 位查询书号。
     * @param messageInstanceId 查询报文实例主键。
     */
    @Transactional(noRollbackFor = BusinessValidationException.class)
    public void registerQuery(
        String channelCode,
        LocalDate queryDate,
        String queryId,
        Long messageInstanceId
    ) {
        register(
            channelCode,
            TYPE_QUERY,
            queryDate,
            queryId,
            messageInstanceId,
            "QUERY_ID_DUPLICATE",
            "本渠道当日查询书号已使用：" + queryId
        );
    }

    /**
     * 登记查复书号。
     *
     * <p>实现要点：按查复方渠道和查复日期登记 `RSPN` 书号；重复抛
     * `REPLY_ID_DUPLICATE`，由调用方返回失败 CIM001。
     *
     * @param channelCode 查复方 6 位渠道代码。
     * @param replyDate 查复日期。
     * @param replyId 8 位查复书号。
     * @param messageInstanceId 查复报文实例主键。
     */
    @Transactional(noRollbackFor = BusinessValidationException.class)
    public void registerReply(
        String channelCode,
        LocalDate replyDate,
        String replyId,
        Long messageInstanceId
    ) {
        register(
            channelCode,
            TYPE_REPLY,
            replyDate,
            replyId,
            messageInstanceId,
            "REPLY_ID_DUPLICATE",
            "本渠道当日查复书号已使用：" + replyId
        );
    }

    /**
     * 登记一个书号并在重复时抛出业务异常。
     *
     * <p>实现要点：先按四列业务键预检，未命中再插入；并发窗口由数据库唯一索引兜底。
     *
     * @param channelCode 6 位渠道代码。
     * @param numberType 书号类型。
     * @param businessDate 业务日期。
     * @param numberValue 8 位书号。
     * @param messageInstanceId 来源报文实例主键。
     * @param errorCode 重复错误码。
     * @param errorMessage 重复错误说明。
     */
    private final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.locks.ReentrantLock> numberLocks =
        new java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.locks.ReentrantLock>();

    /**
     * 在当前事务生命周期内按唯一书号键加互斥锁，避免并发重复书号穿透先查后插触发唯一键 500。
     *
     * @param key 渠道+类型+日期+书号唯一键。
     */
    private void lockKeyForTransaction(String key) {
        java.util.concurrent.locks.ReentrantLock lock = numberLocks.computeIfAbsent(
            key,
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

    private void register(
        String channelCode,
        String numberType,
        LocalDate businessDate,
        String numberValue,
        Long messageInstanceId,
        String errorCode,
        String errorMessage
    ) {
        // 按公共控制分册 4.4：本渠道当日的查询书号与查复书号共享当日唯一约束。
        lockKeyForTransaction(channelCode + "|" + businessDate + "|" + numberValue);
        PublicControlNumberRecord existing = numberMapper.findByChannelDateAndNumber(
            channelCode,
            businessDate,
            numberValue
        );
        if (existing != null) {
            throw new BusinessValidationException(errorCode, errorMessage);
        }
        PublicControlNumberRecord record = new PublicControlNumberRecord();
        record.setId(sequenceSource.next(SEQUENCE));
        record.setChannelCode(channelCode);
        record.setNumberType(numberType);
        record.setBusinessDate(businessDate);
        record.setNumberValue(numberValue);
        record.setMessageInstanceId(messageInstanceId);
        record.setCreatedAt(LocalDateTime.now(clock));
        try {
            numberMapper.insert(record);
        } catch (org.springframework.dao.DuplicateKeyException conflict) {
            throw new BusinessValidationException(errorCode, errorMessage);
        }
    }
}
