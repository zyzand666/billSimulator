package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.RuntimeParameterRecord;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 运行参数键值表持久化。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明运行参数的读取、统计和写入 SQL，不解释参数含义，
 * 也不维护默认值；参数取值校验由策略服务完成。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `findAll`、`findByKey`、`countAll`、`insert` 和
 * `updateValue`；写入是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>参数键唯一；更新必须同时刷新 `updated_at`；SQL 保持 PostgreSQL、GaussDB
 * 和 DM8 可移植，不使用 `ON CONFLICT` 或 `RETURNING`。
 */
@Mapper
public interface RuntimeParameterMapper {
    /**
     * 读取全部运行参数。
     *
     * <p>实现要点：按参数键排序，返回完整的键值列表，供启动导入判断和排查使用。
     *
     * @return 运行参数列表；空集合表示还没有保存过任何参数。
     */
    List<RuntimeParameterRecord> findAll();

    /**
     * 按参数键读取单条运行参数。
     *
     * <p>实现要点：参数键唯一，最多返回一条；键不存在时返回 null。
     *
     * @param paramKey 运行参数键。
     *
     * @return 匹配的参数记录；未命中时返回 null。
     */
    RuntimeParameterRecord findByKey(@Param("paramKey") String paramKey);

    /**
     * 按键前缀读取运行参数。
     *
     * <p>实现要点：用于按命名空间读取一组运行参数（如按渠道区分的下行回调地址），按参数键排序。
     *
     * @param prefix 参数键前缀。
     *
     * @return 匹配的参数列表；无匹配时返回空集合。
     */
    List<RuntimeParameterRecord> findByKeyPrefix(@Param("prefix") String prefix);

    /**
     * 按参数键删除运行参数。
     *
     * <p>实现要点：用于清空可选运行时覆盖项，避免达梦等数据库将空字符串视为 NULL 触发非空约束。
     *
     * @param paramKey 运行参数键。
     *
     * @return 数据库受影响行数。
     */
    int deleteByKey(@Param("paramKey") String paramKey);

    /**
     * 统计运行参数行数。
     *
     * <p>实现要点：只返回计数，供启动时判断是否需要导入旧 properties 文件。
     *
     * @return 参数行数。
     */
    long countAll();

    /**
     * 新增一条运行参数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；参数键冲突由调用方捕获重复键并转为更新。
     *
     * @param record 待写入的参数记录。
     */
    void insert(RuntimeParameterRecord record);

    /**
     * 按参数键更新参数值和更新时间。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；调用方按受影响行数判断参数是否存在。
     *
     * @param paramKey 运行参数键。
     * @param paramValue 新的参数值字符串。
     * @param updatedAt 最后更新时间。
     *
     * @return 数据库受影响行数。
     */
    int updateValue(
        @Param("paramKey") String paramKey,
        @Param("paramValue") String paramValue,
        @Param("updatedAt") LocalDateTime updatedAt
    );
}
