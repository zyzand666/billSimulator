package com.finance.billsim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finance.billsim.domain.ApprovalTaskRecord;
import com.finance.billsim.domain.FileJobRecord;
import com.finance.billsim.domain.ScenarioRuleRecord;
import com.finance.billsim.persistence.mapper.BusinessMapper;
import com.finance.billsim.persistence.mapper.SimulationMapper;
import com.finance.billsim.service.AchievementService;
import com.finance.billsim.service.ApprovalTaskScheduler;
import com.finance.billsim.service.BusinessDateProvider;
import com.finance.billsim.service.BusinessValidationException;
import com.finance.billsim.service.Ccm013CertificateService;
import com.finance.billsim.service.DayEndExecutionCoordinator;
import com.finance.billsim.service.FileSequenceCoordinator;
import com.finance.billsim.service.InboundResult;
import com.finance.billsim.service.ResponsePolicyService;
import com.finance.billsim.service.SampleApprovalService;
import com.finance.billsim.service.ScenarioService;
import com.finance.billsim.service.SecurityKeyService;
import com.finance.billsim.service.Sm2KeyService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

/**
 * 验证 P0/P1 并发安全改造的关键不变量：无锁签名、延迟定时审批执行、
 * 日终非阻塞互斥、响应策略并发写、成就并发同步、密钥并发登记与文件序号并发分配。
 */
@SpringBootTest(properties = {
    "simulator.outbox-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:billsim-concurrency;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ConcurrencyHardeningIntegrationTest {
    @Autowired
    private Ccm013CertificateService certificateService;

    @Autowired
    private DayEndExecutionCoordinator dayEndExecutionCoordinator;

    @Autowired
    private AchievementService achievementService;

    @Autowired
    private ResponsePolicyService responsePolicyService;

    @Autowired
    private SecurityKeyService securityKeyService;

    @Autowired
    private Sm2KeyService sm2KeyService;

    @Autowired
    private FileSequenceCoordinator fileSequenceCoordinator;

    @Autowired
    private BusinessDateProvider businessDateProvider;

    @Autowired
    private ScenarioService scenarioService;

    @Autowired
    private SampleApprovalService sampleApprovalService;

    @Autowired
    private ApprovalTaskScheduler approvalTaskScheduler;

    @Autowired
    private SimulationMapper simulationMapper;

    @Autowired
    private BusinessMapper businessMapper;

    @Test
    void signsCdesConcurrentlyWithoutGlobalLockFailures() throws Exception {
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<Future<String>>();
        for (int i = 0; i < threads; i++) {
            final int index = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                String xml = "<Root><MainBody><MsgId>MSG-" + index + "</MsgId></MainBody>"
                    + "<CdesSgntr>PLACEHOLDER</CdesSgntr></Root>";
                return certificateService.signCdes(xml);
            }));
        }
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        for (Future<String> future : futures) {
            String signed = future.get(10, TimeUnit.SECONDS);
            assertThat(signed).contains("<CdesSgntr>");
            assertThat(signed).doesNotContain("PLACEHOLDER");
        }
        pool.shutdownNow();
    }

    @Test
    void executesDueScheduledApprovalTaskWithoutRejectingExecutingStatus() {
        String pkg = "500000000000000000000000000001";

        ScenarioRuleRecord rule = new ScenarioRuleRecord();
        rule.setRuleName("concurrency-delayed-guarantee");
        rule.setPriority(-2000000);
        rule.setBusinessType("GUARANTEE");
        rule.setMessageCode("NES.004.001");
        rule.setAction("AUTO_ACCEPT");
        rule.setDelaySeconds(1);
        scenarioService.create(rule);

        InboundResult applied = sampleApprovalService.guarantee(pkg, false);
        assertThat(applied.getStatus()).isEqualTo("APPLICATION_ACCEPTED");

        List<ApprovalTaskRecord> dueBefore =
            simulationMapper.findDueApprovalTasks(LocalDateTime.now().plusMinutes(5));
        assertThat(dueBefore).isNotEmpty();
        ApprovalTaskRecord target = dueBefore.get(dueBefore.size() - 1);
        // 把执行时间提前到当前之前，模拟定时器立即扫描到期的延迟待办。
        simulationMapper.resetApprovalTask(
            target.getId(),
            target.getApplicationMessageInstanceId(),
            target.getScenarioRuleId(),
            target.getAction(),
            target.getActionMode(),
            "SCHEDULED",
            LocalDateTime.now().minusSeconds(5),
            null
        );

        approvalTaskScheduler.executeDueTasks();

        ApprovalTaskRecord after = simulationMapper.findApprovalTaskById(target.getId());
        assertThat(after.getActionStatus()).isEqualTo("COMPLETED");
        assertThat(businessMapper.findBillByPackageNo(pkg).getCirculationFlag())
            .isEqualTo("可流通");
    }

    @Test
    void dayEndCoordinatorFailsFastAcrossThreadsAndAllowsSameThreadReentry() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean reentered = new AtomicBoolean(false);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        Future<String> holder = pool.submit(() -> dayEndExecutionCoordinator.runExclusive(
            "模拟日终",
            () -> {
                reentered.set(dayEndExecutionCoordinator.runExclusive("嵌套子任务", () -> true));
                entered.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
                return "done";
            }
        ));
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
        assertThatThrownBy(() -> dayEndExecutionCoordinator.runExclusive("并发冲突", () -> "fail"))
            .isInstanceOf(BusinessValidationException.class)
            .extracting("code")
            .isEqualTo("DAY_END_BUSY");
        release.countDown();
        assertThat(holder.get(5, TimeUnit.SECONDS)).isEqualTo("done");
        assertThat(reentered.get()).isTrue();
        pool.shutdownNow();
    }

    @Test
    void syncsAchievementsConcurrentlyForSameIpWithoutDuplicateOrDeadlock() throws Exception {
        String ip = "10.99.88.77";
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Map<String, Object>>> futures = new ArrayList<Future<Map<String, Object>>>();
        for (int i = 0; i < threads; i++) {
            final boolean reverse = (i % 2) == 1;
            futures.add(pool.submit(() -> {
                Map<String, String> badges = new LinkedHashMap<String, String>();
                if (reverse) {
                    badges.put("badge-z", "2026-11-29T10:00:05");
                    badges.put("badge-a", "2026-11-29T10:00:01");
                } else {
                    badges.put("badge-a", "2026-11-29T10:00:09");
                    badges.put("badge-z", "2026-11-29T10:00:02");
                }
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return achievementService.sync(ip, badges);
            }));
        }
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        for (Future<Map<String, Object>> future : futures) {
            Map<String, Object> synced = future.get(10, TimeUnit.SECONDS);
            assertThat(synced.get("clientIp")).isEqualTo(ip);
        }
        @SuppressWarnings("unchecked")
        Map<String, String> merged = (Map<String, String>) achievementService.load(ip).get("badges");
        assertThat(merged).containsKeys("badge-a", "badge-z");
        pool.shutdownNow();
    }

    @Test
    void togglesResponsePolicyConcurrentlyWithoutDuplicateRuleRows() throws Exception {
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Object>> futures = new ArrayList<Future<Object>>();
        for (int i = 0; i < threads; i++) {
            final boolean accept = (i % 2) == 0;
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return responsePolicyService.setAutoAccept("PLEDGE_RELEASE", accept);
            }));
        }
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        for (Future<Object> future : futures) {
            assertThat(future.get(10, TimeUnit.SECONDS)).isNotNull();
        }
        long count = simulationMapper.findScenarioRules().stream()
            .filter(item -> "DEFAULT_RESPONSE_PLEDGE_RELEASE".equals(item.getRuleName()))
            .count();
        assertThat(count).isEqualTo(1L);
        pool.shutdownNow();
    }

    @Test
    void registersSecurityKeysConcurrentlyWithoutVersionCollisions() throws Exception {
        String memberId = "998877";
        String sysKey = sm2KeyService.systemEncryptionPublicKey();
        securityKeyService.recordSystemDelivery(memberId, sysKey, "REQ-SYS-0", "RES-SYS-0");

        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<Future<Boolean>>();
        for (int i = 0; i < threads; i++) {
            final int idx = i;
            final String channelPub = sm2KeyService.publicKeyDerHex(
                sm2KeyService.generateEphemeralKeyPair()
            );
            futures.add(pool.submit((Callable<Boolean>) () -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return securityKeyService.registerChannelKey(
                    memberId,
                    channelPub,
                    "REQ-CH-" + idx,
                    "RES-CH-" + idx
                );
            }));
        }
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        for (Future<Boolean> future : futures) {
            assertThat(future.get(10, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(securityKeyService.hasChannelKey(memberId)).isTrue();
        pool.shutdownNow();
    }

    @Test
    void allocatesFileJobSequencesConcurrentlyWithoutCollisions() throws Exception {
        LocalDate date = businessDateProvider.currentDate().plusDays(90);
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<Future<Integer>>();
        for (int i = 0; i < threads; i++) {
            final int idx = i;
            futures.add(pool.submit(() -> {
                FileJobRecord job = new FileJobRecord();
                job.setFileType("MESSAGE_RECONCILIATION");
                job.setBusinessDate(date);
                job.setFormatVersion("1.0");
                job.setRunMode("TEST");
                job.setJobStatus("PLANNED");
                job.setGenerationReason("concurrency-test-" + idx);
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return fileSequenceCoordinator.allocateAndInsertJob(job);
            }));
        }
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        Set<Integer> sequences = new HashSet<Integer>();
        for (Future<Integer> future : futures) {
            sequences.add(future.get(10, TimeUnit.SECONDS));
        }
        assertThat(sequences).hasSize(threads);
        assertThat(Collections.min(sequences)).isEqualTo(1);
        assertThat(Collections.max(sequences)).isEqualTo(threads);
        pool.shutdownNow();
    }
}
