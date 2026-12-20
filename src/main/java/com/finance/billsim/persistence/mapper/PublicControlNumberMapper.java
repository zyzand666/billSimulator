package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.PublicControlNumberRecord;
import java.time.LocalDate;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 公共控制查询/查复书号登记的持久化契约。
 *
 * <p><b>职责契约：</b>持久化边界：只声明书号登记和按业务键查询的 SQL，不自行组合业务决策；
 * 唯一性由数据库唯一索引和调用方预检共同保证。
 * <p><b>结构说明：</b>入口为 `insert` 和 `findByNumber`；条件、排序和受影响行数由调用方解释。
 * <p><b>关键不变量：</b>同一渠道、类型、业务日期和书号不得重复插入。
 */
@Mapper
public interface PublicControlNumberMapper {
    /**
     * 写入一条书号登记。
     *
     * <p>实现要点：主键由调用方通过应用序列分配后写入；本方法不做存在性判断。
     *
     * @param record 书号登记记录。
     */
    void insert(PublicControlNumberRecord record);

    /**
     * 按渠道、类型、业务日期和书号读取登记。
     *
     * <p>实现要点：四列精确匹配，未命中返回 null。
     *
     * @param channelCode 6 位渠道代码。
     * @param numberType 书号类型：`QRY` 或 `RSPN`。
     * @param businessDate 查询或查复所属的票交所业务日期，用于按日隔离书号。
     * @param numberValue 8 位书号。
     *
     * @return 返回匹配记录；不存在时返回 null。
     */
    PublicControlNumberRecord findByNumber(
        @Param("channelCode") String channelCode,
        @Param("numberType") String numberType,
        @Param("businessDate") LocalDate businessDate,
        @Param("numberValue") String numberValue
    );

    /**
     * 按渠道、业务日期和书号查询（不区分 QRY/RSPN），用于校验同渠道当日查询/查复书号共享唯一。
     *
     * @param channelCode 6 位渠道代码。
     * @param businessDate 业务日期。
     * @param numberValue 8 位书号。
     *
     * @return 任一类型已登记时返回匹配记录，否则返回 null。
     */
    PublicControlNumberRecord findByChannelDateAndNumber(
        @Param("channelCode") String channelCode,
        @Param("businessDate") LocalDate businessDate,
        @Param("numberValue") String numberValue
    );
}
