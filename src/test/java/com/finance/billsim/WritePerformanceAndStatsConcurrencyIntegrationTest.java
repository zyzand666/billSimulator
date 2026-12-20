package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;

import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.OutboxRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.persistence.mapper.OutboxMapper;
import com.finance.billsim.service.BillQueryFeedService;
import com.finance.billsim.service.MessageQueryFeedService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallbackWithoutResult;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 验证 V73 写入性能优化：
 * <ul>
 *   <li>8 线程高并发长事务同时写入多条 {@code sim_message} 与 {@code sim_bill} 时，
 *       {@code sim_message_stats}/{@code sim_bill_stats} 零死锁且总计数与主表严格一致；</li>
 *   <li>事务回滚时缓冲统计增量零污染；</li>
 *   <li>{@code OutboxMapper.markSentWithEndpoint}/{@code markFailedWithEndpoint} 单次更新同步报文投递摘要；</li>
 *   <li>{@code MessageMapper.markProcessed} 单次更新内联同步 {@code business_result_status}。</li>
 * </ul>
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "simulator.downlink-endpoint-url=http://127.0.0.1:65535/downlink",
    "spring.datasource.hikari.maximum-pool-size=4",
    "spring.datasource.hikari.connection-timeout=5000",
    "spring.datasource.url=jdbc:h2:mem:billsim-write-perf;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class WritePerformanceAndStatsConcurrencyIntegrationTest {

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private OutboxMapper outboxMapper;

    @Autowired
    private MessageQueryFeedService messageFeedService;

    @Autowired
    private BillQueryFeedService billFeedService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void concurrentMultiMessageTransactionsStayDeadlockFreeAndExact() throws Exception {
        final int workers = 8;
        final int txPerWorker = 15;
        final int msgsPerTx = 4; // 1 inbound + 3 outbound = 480 messages, 120 bills
        final TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        final AtomicInteger seq = new AtomicInteger(1);
        final List<Throwable> errors = Collections.synchronizedList(new ArrayList<Throwable>());
        final CountDownLatch startGate = new CountDownLatch(1);
        final CountDownLatch doneLatch = new CountDownLatch(workers);
        ExecutorService pool = Executors.newFixedThreadPool(workers);

        try {
            for (int w = 0; w < workers; w++) {
                pool.submit(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            startGate.await();
                            for (int i = 0; i < txPerWorker; i++) {
                                final int batchNo = seq.getAndIncrement();
                                txTemplate.execute(new TransactionCallbackWithoutResult() {
                                    @Override
                                    protected void doInTransactionWithoutResult(TransactionStatus status) {
                                        LocalDateTime now = LocalDateTime.now();
                                        String pkg = String.format("59990000000000000000000%07d", batchNo);
                                        BillRecord bill = newBill(pkg);
                                        businessMapper.insertBill(bill);
                                        businessMapper.updateBillState(
                                            bill.getId(), "已收票", "可流通", "EM00",
                                            "100000001", "ENT-A", "100001",
                                            0L
                                        );

                                        MessageRecord inMsg = newMessage(
                                            "NES.001.001", "U",
                                            String.format("1000002026121100000000000%08d", batchNo * 10),
                                            pkg, "RECEIVED", now
                                        );
                                        messageMapper.insert(inMsg);
                                        messageMapper.markProcessed(inMsg.getId(), "COMPLETED", "R0I000", null, null);

                                        for (int k = 1; k < msgsPerTx; k++) {
                                            MessageRecord outMsg = newMessage(
                                                "CIM.001.002", "D",
                                                String.format("0000002026121100000000000%08d", batchNo * 10 + k),
                                                pkg, "GENERATED", now
                                            );
                                            messageMapper.insert(outMsg);
                                        }
                                    }
                                });
                            }
                        } catch (Throwable ex) {
                            errors.add(ex);
                        } finally {
                            doneLatch.countDown();
                        }
                    }
                });
            }
            startGate.countDown();
            doneLatch.await();
        } finally {
            pool.shutdownNow();
        }

        assertThat(errors).isEmpty();

        // 验证事务回滚不会污染缓冲统计
        long msgTotalBeforeRollback = querySum("sim_message_stats", "TOTAL");
        long billTotalBeforeRollback = querySum("sim_bill_stats", "TOTAL");
        txTemplate.execute(new TransactionCallbackWithoutResult() {
            @Override
            protected void doInTransactionWithoutResult(TransactionStatus status) {
                LocalDateTime now = LocalDateTime.now();
                BillRecord rollbackBill = newBill("599900000000000000000009999999");
                businessMapper.insertBill(rollbackBill);
                MessageRecord rollbackMsg = newMessage(
                    "NES.001.001", "U", "100000202612110000000000099999999",
                    rollbackBill.getPackageNo(), "RECEIVED", now
                );
                messageMapper.insert(rollbackMsg);
                // 事务内读己所写应立即看到 +1
                assertThat(billFeedService.getStatsSnapshot().total).isEqualTo(billTotalBeforeRollback + 1);
                assertThat(messageFeedService.getTotalMessageCount()).isEqualTo(msgTotalBeforeRollback + 1);
                status.setRollbackOnly();
            }
        });

        long actualMsgs = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sim_message", Long.class);
        long actualBills = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sim_bill", Long.class);
        assertThat(querySum("sim_message_stats", "TOTAL")).isEqualTo(actualMsgs);
        assertThat(querySum("sim_bill_stats", "TOTAL")).isEqualTo(actualBills);
        assertThat(querySum("sim_message_stats", "TOTAL")).isEqualTo(msgTotalBeforeRollback);
        assertThat(querySum("sim_bill_stats", "TOTAL")).isEqualTo(billTotalBeforeRollback);
    }

    @Test
    void mergedOutboxUpdatesAndInlineResultStatusSyncAccurately() {
        LocalDateTime now = LocalDateTime.now();
        MessageRecord msg = newMessage(
            "NES.002.001", "U", "100000202612110000000000088880001",
            "599900000000000000000008888001", "RECEIVED", now
        );
        messageMapper.insert(msg);
        messageMapper.markProcessed(msg.getId(), "COMPLETED", "R0I000", null, null);
        MessageRecord processed = messageMapper.findById(msg.getId());
        assertThat(processed.getBusinessResultStatus()).isEqualTo("SUCCESS");

        MessageRecord down = newMessage(
            "CIM.003.002", "D", "000000202612110000000000088880002",
            "599900000000000000000008888001", "GENERATED", now
        );
        messageMapper.insert(down);

        OutboxRecord outbox = new OutboxRecord();
        outbox.setMessageInstanceId(down.getId());
        outbox.setTaskType("DOWNLINK_NOTICE");
        outbox.setPriority(10);
        outbox.setBusinessDate(LocalDate.of(2026, 12, 11));
        outbox.setTargetParticipantCode("100000");
        outbox.setTargetKind("HTTP");
        outbox.setEndpointUrl("http://127.0.0.1:18080/old");
        outbox.setSequenceNo(1);
        outbox.setSendStatus("STAGED");
        outbox.setScheduledAt(now);
        outbox.setMaxRetryCount(3);
        outboxMapper.insert(outbox);

        outboxMapper.markSentWithEndpoint(outbox.getId(), "http://127.0.0.1:18080/load-test", now.plusSeconds(1));
        MessageRecord afterSent = messageMapper.findById(down.getId());
        assertThat(afterSent.getSendStatus()).isEqualTo("SENT");
        assertThat(afterSent.getDeliveryEndpointUrl()).isEqualTo("http://127.0.0.1:18080/load-test");

        outboxMapper.markFailedWithEndpoint(
            outbox.getId(),
            "http://127.0.0.1:18080/fail-sink",
            "HTTP_503",
            "simulated overload",
            now.plusSeconds(2)
        );
        MessageRecord afterFail = messageMapper.findById(down.getId());
        assertThat(afterFail.getSendStatus()).isEqualTo("FAILED");
        assertThat(afterFail.getDeliveryEndpointUrl()).isEqualTo("http://127.0.0.1:18080/fail-sink");
    }

    @Test
    void nonTransactionalHighConcurrencyExceedingPoolSizeDoesNotStarvePool() throws Exception {
        // 连接池上限仅 4，启动 16 个非事务并发线程同时触发 OutboxMapper + MessageQuerySyncInterceptor，
        // 验证 ExecutorJdbcContext 单连接复用彻底杜绝 2-connection 连接池饥饿死锁。
        final int packetCount = 48;
        final List<Long> outboxIds = new ArrayList<Long>(packetCount);
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < packetCount; i++) {
            MessageRecord down = newMessage(
                "CIM.003.002", "D",
                String.format("00000020261211000000000007777%04d", i),
                "599900000000000000000007777001", "GENERATED", now
            );
            messageMapper.insert(down);
            OutboxRecord outbox = new OutboxRecord();
            outbox.setMessageInstanceId(down.getId());
            outbox.setTaskType("DOWNLINK_NOTICE");
            outbox.setPriority(10);
            outbox.setBusinessDate(LocalDate.of(2026, 12, 11));
            outbox.setTargetParticipantCode("100000");
            outbox.setTargetKind("HTTP");
            outbox.setEndpointUrl("http://127.0.0.1:18080/old");
            outbox.setSequenceNo(1);
            outbox.setSendStatus("STAGED");
            outbox.setScheduledAt(now);
            outbox.setMaxRetryCount(3);
            outboxMapper.insert(outbox);
            outboxIds.add(outbox.getId());
        }

        final int workers = 16;
        final AtomicInteger cursor = new AtomicInteger(0);
        final List<Throwable> errors = Collections.synchronizedList(new ArrayList<Throwable>());
        final CountDownLatch startGate = new CountDownLatch(1);
        final CountDownLatch doneLatch = new CountDownLatch(workers);
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        try {
            for (int w = 0; w < workers; w++) {
                pool.submit(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            startGate.await();
                            while (true) {
                                int idx = cursor.getAndIncrement();
                                if (idx >= packetCount) {
                                    break;
                                }
                                outboxMapper.markSentWithEndpoint(
                                    outboxIds.get(idx),
                                    "http://127.0.0.1:8080/api/load-test/sink",
                                    LocalDateTime.now()
                                );
                            }
                        } catch (Throwable ex) {
                            errors.add(ex);
                        } finally {
                            doneLatch.countDown();
                        }
                    }
                });
            }
            startGate.countDown();
            doneLatch.await();
        } finally {
            pool.shutdownNow();
        }
        assertThat(errors).isEmpty();
    }

    private long querySum(String table, String statKey) {
        Long val = jdbcTemplate.queryForObject(
            "SELECT COALESCE(SUM(stat_count), 0) FROM " + table + " WHERE stat_key = ?",
            Long.class,
            statKey
        );
        return val == null ? 0L : val.longValue();
    }

    private static BillRecord newBill(String packageNo) {
        BillRecord bill = new BillRecord();
        bill.setPackageNo(packageNo);
        bill.setRangeStartNo(1L);
        bill.setRangeEndNo(100L);
        bill.setOriginalPackageNo(packageNo);
        bill.setMediaCode("ME02");
        bill.setBillType("AC01");
        bill.setBillSource("CS01");
        bill.setFaceAmount(new BigDecimal("1.00"));
        bill.setStandardAmount(new BigDecimal("0.01"));
        bill.setIssueDate(LocalDate.of(2026, 1, 1));
        bill.setDueDate(LocalDate.of(2026, 6, 1));
        bill.setBillStatus("已出票");
        bill.setCirculationFlag("不可流通");
        bill.setRiskStatus("RS00");
        bill.setTransferabilityMark("EM00");
        bill.setCurrentHolderParticipantCode("100000001");
        bill.setCurrentHolderParticipantIdentifier("ENT-A");
        bill.setCurrentHolderChannelCode("100001");
        bill.setDrawerParticipantCode("100000001");
        bill.setDrawerParticipantIdentifier("ENT-A");
        bill.setDrawerChannelCode("100001");
        bill.setAcceptorParticipantCode("100000001");
        bill.setAcceptorParticipantIdentifier("100000001");
        bill.setAcceptorChannelCode("100001");
        bill.setPayeeParticipantCode("200000002");
        bill.setPayeeParticipantIdentifier("ENT-B");
        bill.setPayeeChannelCode("200002");
        bill.setSplitFlag(1);
        bill.setFrozenFlag(0);
        bill.setStopPaymentFlag(0);
        bill.setSettledFlag(0);
        bill.setOverdueFlag(0);
        return bill;
    }

    private static MessageRecord newMessage(
        String code,
        String direction,
        String messageId,
        String packageNo,
        String processingStatus,
        LocalDateTime now
    ) {
        MessageRecord m = new MessageRecord();
        m.setMessageCode(code);
        m.setMessageVersion(code.substring(code.lastIndexOf('.') + 1));
        m.setDirection(direction);
        m.setMessageId(messageId);
        m.setCorrelationId("CORR-" + messageId);
        m.setBusinessPackageNo(packageNo);
        m.setBusinessSubrange("000000000001,000000000100");
        m.setSenderParticipantCode("100000001");
        m.setReceiverParticipantCode("000000000");
        m.setMessageOrigin("SIM_TEST");
        m.setProcessingStatus(processingStatus);
        m.setVersionNo(0L);
        m.setReceivedAt(now);
        m.setCreatedAt(now);
        m.setUpdatedAt(now);
        return m;
    }
}
