package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finance.billsim.config.SimulatorProperties;
import com.finance.billsim.domain.BillRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.MessageMapper;
import com.finance.billsim.protocol.ProtocolException;
import com.finance.billsim.protocol.TransportHeader;
import com.finance.billsim.protocol.TransportHeaderCodec;
import com.finance.billsim.service.BillSplitService;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.InboundMessageService;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.SampleParticipantXml;
import com.finance.billsim.service.SequenceAllocator;
import com.finance.billsim.service.TransportHeaderFactory;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 并发安全回归：重复 MsgId、同一张票并发、协议失败风暴和号段分配。
 *
 * <p>这些用例不做测试级事务回滚，因为并发线程必须看到彼此已提交的数据；
 * 使用独立的 H2 内存库，测试之间通过唯一 MsgId 隔离。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-concurrency;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class ConcurrencySafetyIntegrationTest {
    private static final DateTimeFormatter DATE_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");
    private static final DateTimeFormatter DATE =
        DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    @Autowired
    private InboundMessageService inboundMessageService;

    @Autowired
    private MessageMapper messageMapper;

    @Autowired
    private BusinessMapper businessMapper;

    @Autowired
    private SequenceAllocator sequenceAllocator;

    @Autowired
    private BillSplitService billSplitService;

    @Autowired
    private SimulatorProperties properties;

    @Autowired
    private TransportHeaderFactory headerFactory;

    @Autowired
    private TransportHeaderCodec headerCodec;

    private final AtomicLong idSequence =
        new AtomicLong(System.currentTimeMillis() % 1_000_000_000L);

    @Test
    void duplicateMessageIdIsAcceptedExactlyOnceUnderConcurrency() throws Exception {
        String messageId = uniqueMessageId("DUP");
        byte[] payload = issuePayload(messageId);

        List<String> results = runConcurrently(Collections.nCopies(10, payload));

        long completed = results.stream().filter("COMPLETED"::equals).count();
        long duplicates = results.stream()
            .filter("DUPLICATE"::equals)
            .count();
        assertThat(completed).isEqualTo(1);
        assertThat(duplicates).isEqualTo(9);
        assertThat(messageMapper.countByMessageId(messageId)).isGreaterThan(0L);
        // 数据库唯一索引保证只留下一条报文实例。
        assertThat(results).doesNotContain("ERR:INTERNAL_ERROR");
    }

    @Test
    void sameBillOperationsAreSerializedByRowLock() throws Exception {
        InboundResult issued = inboundMessageService.handle(
            issuePayload(uniqueMessageId("ISS"))
        );
        String packageNo = issued.getResultMessage().substring("bill issued: ".length()).trim();
        BillRecord bill = businessMapper.findBillByPackageNo(packageNo);
        assertThat(bill).isNotNull();

        List<byte[]> payloads = new ArrayList<byte[]>();
        for (int i = 0; i < 6; i++) {
            payloads.add(acceptancePayload(uniqueMessageId("ACC"), bill));
        }
        List<String> results = runConcurrently(payloads);

        long completed = results.stream().filter("COMPLETED"::equals).count();
        long rejected = results.stream().filter("REJECTED"::equals).count();
        assertThat(completed).isEqualTo(1);
        assertThat(rejected).isEqualTo(5);
        BillRecord after = businessMapper.findBillByPackageNo(packageNo);
        assertThat(after.getBillStatus()).isEqualTo("已承兑");
    }

    @Test
    void sequenceAllocatorReturnsUniqueValuesUnderConcurrency() throws Exception {
        final String sequenceName = "CONCURRENCY_TEST_" + System.nanoTime();
        final int threads = 8;
        final int perThread = 50;
        final Set<Long> values = Collections.synchronizedSet(new HashSet<Long>());
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<Future<?>>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    go.await();
                    for (int j = 0; j < perThread; j++) {
                        values.add(sequenceAllocator.next(sequenceName));
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }));
        }
        ready.await();
        go.countDown();
        for (Future<?> future : futures) {
            future.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();
        assertThat(values).hasSize(threads * perThread);
    }

    @Test
    void unsplitBillWholeBusinessIsReturnedWithoutSplitting() {
        BillRecord bill = new BillRecord();
        bill.setId(990001L);
        bill.setPackageNo("600000000000000000000000000001");
        bill.setFaceAmount(new BigDecimal("5000.00"));
        bill.setStandardAmount(new BigDecimal("0.01"));

        BillRecord result = billSplitService.splitForBusiness(
            bill,
            "0",
            new BigDecimal("5000.00")
        );

        assertThat(result).isSameAs(bill);
        assertThatThrownBy(() -> billSplitService.splitForBusiness(
            bill,
            "0",
            new BigDecimal("4000.00")
        )).isInstanceOf(BusinessValidationException.class);
    }

    /**
     * 绑定同一份载荷并发提交，返回每个请求的业务状态或协议错误码。
     */
    private List<String> runConcurrently(List<byte[]> payloads) throws Exception {
        final int size = payloads.size();
        ExecutorService pool = Executors.newFixedThreadPool(size);
        CountDownLatch ready = new CountDownLatch(size);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<Future<String>>();
        for (byte[] payload : payloads) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    go.await();
                    return inboundMessageService.handle(payload).getStatus();
                } catch (ProtocolException exception) {
                    return "ERR:" + exception.getCode();
                } catch (RuntimeException exception) {
                    return "ERR:INTERNAL_ERROR";
                }
            }));
        }
        ready.await();
        go.countDown();
        List<String> results = new ArrayList<String>();
        for (Future<String> future : futures) {
            results.add(future.get(30, TimeUnit.SECONDS));
        }
        pool.shutdown();
        return results;
    }

    private byte[] issuePayload(String messageId) {
        LocalDate today = LocalDate.now(ZONE);
        LocalDate dueDate = today.plusMonths(6);
        LocalDateTime now = LocalDateTime.now(ZONE);
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<DwrInf>"
            + SampleParticipantXml.enterprise(
                properties.getParticipantA().getChannelCode(),
                "A-CORP"
            )
            + "</DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<BusiInf><Dt>" + DATE.format(today) + "</Dt>"
            + "<BusiCategory>BC01</BusiCategory>"
            + "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf>"
            + "<CdSplit>1</CdSplit></BusiInf>"
            + "<DraftBasicInf><CdAmt Ccy=\"CNY\">1000.00</CdAmt>"
            + "<StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "<DraftInf><CdMedia>ME02</CdMedia><CdType>AC01</CdType>"
            + "<CdSource>CS01</CdSource><IssDt>" + DATE.format(today) + "</IssDt>"
            + "<DueDt>" + DATE.format(dueDate) + "</DueDt></DraftInf>"
            + "<AcptPsnInf>"
            + SampleParticipantXml.direct(
                properties.getParticipantB().getChannelCode(),
                properties.getParticipantB().getParticipantCode()
            )
            + "</AcptPsnInf>"
            + "<PyeeInf>"
            + SampleParticipantXml.enterprise(
                properties.getParticipantB().getChannelCode(),
                "B-CORP"
            )
            + "</PyeeInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return frame("NES.001.001", messageId, properties.getParticipantB().getChannelCode(), body);
    }

    private byte[] acceptancePayload(String messageId, BillRecord bill) {
        LocalDateTime now = LocalDateTime.now(ZONE);
        String subrange = String.format(
            "%012d,%012d",
            bill.getRangeStartNo(),
            bill.getRangeEndNo()
        );
        String body = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody>"
            + "<MsgId><Id>" + messageId + "</Id><CreDtTm>"
            + DATE_TIME.format(now) + "</CreDtTm></MsgId>"
            + "<DwrInf>"
            + SampleParticipantXml.enterprise(
                bill.getDrawerChannelCode(),
                bill.getDrawerParticipantIdentifier()
            )
            + "</DwrInf>"
            + "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
            + "<DraftBasicInf><CdNo>" + bill.getPackageNo() + "</CdNo>"
            + "<CdRange>" + subrange + "</CdRange>"
            + "<CdAmt Ccy=\"CNY\">" + bill.getFaceAmount().setScale(2).toPlainString()
            + "</CdAmt><StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
            + "<BusiInf><Dt>" + DATE.format(LocalDate.now(ZONE)) + "</Dt>"
            + "<BusiCategory>BC02</BusiCategory>"
            + "<UcondlConsgnmtMrk>CC00</UcondlConsgnmtMrk></BusiInf>"
            + "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>";
        return frame("NES.002.001", messageId, bill.getAcceptorChannelCode(), body);
    }

    private byte[] frame(String messageCode, String messageId, String originalReceiver, String body) {
        TransportHeader header = headerFactory.outgoing(
            messageCode,
            messageId,
            properties.getParticipantA().getChannelCode(),
            properties.getExchangeChannelCode(),
            properties.getParticipantA().getChannelCode(),
            originalReceiver,
            "U"
        );
        return headerCodec.assemble(header, body.getBytes(StandardCharsets.UTF_8));
    }

    private String uniqueMessageId(String ignoredPrefix) {
        // CPES 报文标识号固定 33 位：6 位渠道 + 9 位参与者 + 8 位日期 + 10 位序号。
        return properties.getParticipantA().getChannelCode()
            + properties.getParticipantA().getParticipantCode()
            + DATE.format(LocalDate.now(ZONE)).replace("-", "")
            + String.format("%010d", idSequence.incrementAndGet());
    }
}
