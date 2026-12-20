package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.ChannelCertificateRecord;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * CCM.013.002 渠道数字证书绑定注册表的持久化契约。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明渠道证书行的查询和写入 SQL，不验签、不生成报文、
 * 不生成 CIM.001.002，也不判断登录门禁。
 * <p><b>结构说明：</b>查询包括按渠道读取当前生效证书、加锁读取、按渠道读取历史、按指纹读取和全量列表；
 * 写入包括新增和带版本号更新。`ACTIVE_CHANNEL_CODE` 只对当前生效行写渠道代码，
 * 由唯一索引保证一个渠道最多一条生效证书。
 * <p><b>关键不变量：</b>`lockActiveByChannel` 必须使用 `FOR UPDATE`；更新必须带 `version_no`，
 * 受影响行数不等于 1 时由调用方按并发冲突处理；注销历史行必须清理 `active_channel_code`。
 */
@Mapper
public interface ChannelCertificateMapper {
    /**
     * 按渠道读取当前生效的数字证书。
     *
     * <p>实现要点：使用 `active_channel_code` 唯一索引精确匹配，只返回 `ACTIVE` 行；
     * 渠道没有绑定时返回空。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 返回当前生效证书；没有绑定时返回 `null`。
     */
    ChannelCertificateRecord findActiveByChannel(
        @Param("channelCode") String channelCode
    );

    /**
     * 按渠道加行锁读取当前生效证书，供 CC00/CC02 串行化更新。
     *
     * <p>实现要点：使用 `SELECT ... FOR UPDATE` 锁定当前生效行；没有绑定时返回空，
     * 由调用方插入并由唯一索引兜底并发首次绑定。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 返回加锁后的证书；没有绑定时返回 `null`。
     */
    ChannelCertificateRecord lockActiveByChannel(
        @Param("channelCode") String channelCode
    );

    /**
     * 按渠道和证书指纹读取一行历史证书。
     *
     * <p>实现要点：使用渠道代码和指纹联合唯一索引；用于重复 CC00 幂等判断和撤销前核对。
     *
     * @param channelCode 6 位业务办理渠道代码。
     * @param fingerprint 证书 DER 的 SHA-256 指纹。
     *
     * @return 返回匹配证书；没有登记时返回 `null`。
     */
    ChannelCertificateRecord findByChannelAndFingerprint(
        @Param("channelCode") String channelCode,
        @Param("fingerprint") String fingerprint
    );

    /**
     * 查询指定渠道的全部证书历史。
     *
     * <p>实现要点：按更新时间倒序返回，供页面展示当前生效、被替换和已撤销的证书。
     *
     * @param channelCode 6 位业务办理渠道代码。
     *
     * @return 返回该渠道的证书历史；没有记录时返回空集合。
     */
    List<ChannelCertificateRecord> findByChannel(
        @Param("channelCode") String channelCode
    );

    /**
     * 查询全部渠道证书历史，供公共控制页面的绑定面板展示。
     *
     * <p>实现要点：按渠道代码、更新时间倒序排列；只读取证书注册表，渠道名称由服务层合并目标列表。
     *
     * @return 返回全部证书行；没有记录时返回空集合。
     */
    List<ChannelCertificateRecord> findAll();

    /**
     * 新增一条渠道数字证书绑定记录。
     *
     * <p>实现要点：主键由调用方通过 `SequenceSource` 分配；新绑定写入时同时设置
     * `active_channel_code` 和 `certificate_status=ACTIVE`。
     *
     * @param record 待持久化的证书记录。
     */
    void insert(ChannelCertificateRecord record);

    /**
     * 按主键和版本号更新证书行，返回受影响行数供并发冲突判断。
     *
     * <p>实现要点：更新状态、变更类型、撤销证据、绑定证据、`active_channel_code` 和 `updated_at`，
     * 同时把 `version_no` 加一；`WHERE` 条件必须同时匹配 `id` 和旧版本号。
     *
     * @param record 已带最新字段和旧版本号的证书记录。
     *
     * @return 返回受影响行数；0 表示版本冲突或记录不存在。
     */
    int update(ChannelCertificateRecord record);
}
