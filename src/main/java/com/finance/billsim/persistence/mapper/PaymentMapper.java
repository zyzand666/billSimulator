package com.finance.billsim.persistence.mapper;

import com.finance.billsim.domain.ClearingRequestRecord;
import com.finance.billsim.domain.PaymentRecord;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 付款、清算请求和清算通知持久化。
 *
 * <p><b>职责契约：</b>持久化边界：本类只声明 SQL 查询和写入契约，不自行组合跨表业务决策；条件更新的受影响行数由调用方用于存在性、幂等或并发冲突判断。
 * <p><b>结构说明：</b>对外 SQL 契约包括 `insertPayment`、`findPaymentById`、`findPaymentByApplication`、`findPaymentByBusinessCase`、`findLatestPaymentByBill`、`findActivePaymentByBill`、`findPayments`、`updatePaymentStatus`；查询是否为空、更新是否命中由调用方按受影响行数处理。
 * <p><b>关键不变量：</b>SQL 的条件、排序和受影响行数是业务语义的一部分，Mapper 不得隐式改写调用方条件。
 */
@Mapper
public interface PaymentMapper {
    /**
     * 向数据库写入付款记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertPayment(PaymentRecord record);
    /**
     * 从数据库读取`PaymentById`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `PaymentRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    PaymentRecord findPaymentById(@Param("id") Long id);

    /**
     * 按主键锁定付款记录，供日终自动拒付等并发状态变更使用。
     *
     * <p>实现要点：使用 `FOR UPDATE` 取得行锁；同一付款被重复处理时，后到事务在锁释放后
     * 重新读取状态并按已处理跳过。
     *
     * @param id 付款记录主键。
     *
     * @return 返回匹配的 `PaymentRecord`；未命中时返回 `null`。
     */
    PaymentRecord findPaymentByIdForUpdate(@Param("id") Long id);
    /**
     * 从数据库读取付款申请，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param applicationMessageInstanceId 申请相关报文实例数据库主键。
     *
     * @return 返回匹配的 `PaymentRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    PaymentRecord findPaymentByApplication(
        @Param("applicationMessageInstanceId") Long applicationMessageInstanceId
    );
    /**
     * 从数据库读取付款业务案例，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param businessCaseId 业务案例主键。
     *
     * @return 返回匹配的 `PaymentRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    PaymentRecord findPaymentByBusinessCase(@Param("businessCaseId") Long businessCaseId);
    /**
     * 从数据库读取`LatestPaymentByBill`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param billId 票据主档数据库主键。
     *
     * @return 返回匹配的 `PaymentRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    PaymentRecord findLatestPaymentByBill(@Param("billId") Long billId);
    /**
     * 从数据库读取主动付款票据，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param billId 票据主档数据库主键。
     *
     * @return 返回匹配的 `PaymentRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    PaymentRecord findActivePaymentByBill(@Param("billId") Long billId);
    /**
     * 从数据库读取`Payments`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回付款记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<PaymentRecord> findPayments();

    /**
     * 按票据包号与付款类型条件查询最近付款记录（带上限，避免百万级全表加载）。
     */
    List<PaymentRecord> findPaymentsFiltered(
        @Param("packageNo") String packageNo,
        @Param("paymentType") String paymentType,
        @Param("limit") int limit
    );
    /**
     * 按 SQL 条件更新付款状态字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param responseMessageInstanceId 应答相关报文实例数据库主键。
     * @param failureCode 失败代码字符串值，具体格式由对应协议字段约束。
     * @param failureReason 失败reason字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updatePaymentStatus(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("responseMessageInstanceId") Long responseMessageInstanceId,
        @Param("failureCode") String failureCode,
        @Param("failureReason") String failureReason
    );
    /**
     * 按 SQL 条件更新付款清算字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param failureCode 失败代码字符串值，具体格式由对应协议字段约束。
     * @param failureReason 失败reason字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updatePaymentClearing(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("failureCode") String failureCode,
        @Param("failureReason") String failureReason
    );

    /**
     * 向数据库写入清算请求记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param record 待持久化的业务记录或状态记录。
     */
    void insertClearingRequest(ClearingRequestRecord record);
    /**
     * 从数据库读取`ClearingRequestById`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     *
     * @return 返回匹配的 `ClearingRequestRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    ClearingRequestRecord findClearingRequestById(@Param("id") Long id);

    /**
     * 按主键加行锁读取清算请求，避免排队清算结果被并发重复完成或覆盖。
     *
     * @param id 清算请求主键。
     *
     * @return 匹配的清算请求记录。
     */
    ClearingRequestRecord findClearingRequestByIdForUpdate(@Param("id") Long id);

    /**
     * 按清算结算对账文件的交收单编号查找对应请求。
     *
     * <p>实现要点：按交收单唯一键匹配，供对账查看相关票据区间。
     *
     * @param deliveryOrderNo 对账记录中的交收单编号。
     * @return 匹配的清算请求，无匹配时返回空。
     */
    ClearingRequestRecord findClearingByDeliveryOrderNo(@Param("deliveryOrderNo") String deliveryOrderNo);
    /**
     * 从数据库读取清算付款，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param paymentId 付款业务标识。
     *
     * @return 返回匹配的 `ClearingRequestRecord`；未命中时按方法实现返回 `null` 或空结果。
     */
    ClearingRequestRecord findClearingByPayment(@Param("paymentId") Long paymentId);
    /**
     * 从数据库读取`ClearingRequests`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回清算请求记录结果列表；空集合表示查询成功但无匹配记录。
     */
    List<ClearingRequestRecord> findClearingRequests();

    /**
     * 按清算状态查询最近清算请求（命中 idx_sim_clearing_status_queued，带上限）。
     */
    List<ClearingRequestRecord> findClearingRequestsByStatus(
        @Param("status") String status,
        @Param("limit") int limit
    );

    /**
     * 按票据包号与清算状态条件查询最近清算请求（带上限，避免全表加载进内存）。
     */
    List<ClearingRequestRecord> findClearingRequestsFiltered(
        @Param("packageNo") String packageNo,
        @Param("status") String status,
        @Param("limit") int limit
    );

    /** 统计指定状态的清算请求数量。 */
    long countClearingRequestsByStatus(@Param("status") String status);

    /** 统计清算请求总条数。 */
    long countAllClearingRequests();
    /**
     * 按 SQL 条件更新清算状态字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param id 业务记录数据库主键。
     * @param status 需要写入或查询的业务状态。
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param failureCode 失败代码字符串值，具体格式由对应协议字段约束。
     * @param failureReason 失败reason字符串值，具体格式由对应协议字段约束。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int updateClearingStatus(
        @Param("id") Long id,
        @Param("status") String status,
        @Param("resultCode") String resultCode,
        @Param("failureCode") String failureCode,
        @Param("failureReason") String failureReason
    );

    /**
     * 向数据库写入清算通知记录，并由 MyBatis 回填主键或返回受影响行数。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param clearingRequestId 清算请求业务标识。
     * @param messageInstanceId 报文instance业务标识。
     * @param messageCode CPES 报文编号。
     * @param resultCode 结果代码字符串值，具体格式由对应协议字段约束。
     * @param failureCode 失败代码字符串值，具体格式由对应协议字段约束。
     */
    void insertClearingNotice(
        @Param("clearingRequestId") Long clearingRequestId,
        @Param("messageInstanceId") Long messageInstanceId,
        @Param("messageCode") String messageCode,
        @Param("resultCode") String resultCode,
        @Param("failureCode") String failureCode
    );
    /**
     * 从数据库读取`ClearingNotices`，并映射为声明的领域记录。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @return 返回mapstring结果列表；空集合表示查询成功但无匹配记录。
     */
    List<Map<String, Object>> findClearingNotices();

    /**
     * 按票据包号条件查询最近清算通知（带上限，避免百万级全表加载）。
     */
    List<Map<String, Object>> findClearingNoticesFiltered(
        @Param("packageNo") String packageNo,
        @Param("limit") int limit
    );

    /**
     * 按 SQL 条件更新`BillSettled`字段，返回受影响行数供并发和存在性判断。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param billId 票据主档数据库主键。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int markBillSettled(@Param("billId") Long billId);
    /**
     * 完成`MaturedBill`对应的 MyBatis SQL 映射，并返回查询或更新的结果。
     *
     * <p>实现要点：这是 MyBatis Mapper 接口声明；SQL 在本项目映射文件中执行，Java 层不实现额外业务判断。
     *
     * @param packageNo 30 位 CPES 票据包号。
     * @param dueDate 到期日期业务日期。
     *
     * @return 返回数据库受影响行数、计数或业务序号。
     */
    int prepareMaturedBill(
        @Param("packageNo") String packageNo,
        @Param("dueDate") java.time.LocalDate dueDate
    );
}
