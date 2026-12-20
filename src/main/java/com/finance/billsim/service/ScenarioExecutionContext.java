package com.finance.billsim.service;

import com.finance.billsim.domain.MessageRecord;
import com.finance.billsim.domain.OutboxRecord;

/**
 * 场景造票工厂与批量压测造票的线程级受控执行上下文。
 *
 * <p><b>职责契约：</b>仅允许 {@link ScenarioFactoryService} 与 {@link LoadTestEngineService}
 * 在受控编排步骤时开启，严禁由外部 HTTP 请求头伪造。用于在保留全部 XSD、金额、子票区间、
 * 主体资格与状态机校验的前提下，受控豁免外部渠道三级准入门禁/营业时间门禁、按需抑制中间过渡步骤的
 * 外部 Outbox 下发、捕获压测蓄水 Outbox 任务，以及为内部虚拟步骤提供确定的应答决策。
 */
public final class ScenarioExecutionContext {
    private static final ThreadLocal<State> CURRENT = new ThreadLocal<State>();

    private ScenarioExecutionContext() {
    }

    /**
     * 压测蓄水模式下的 Outbox 捕获回调接口。
     */
    public interface StagedOutboxListener {
        void onStaged(OutboxRecord outbox, MessageRecord message);
    }

    public static Scope enter(
        Long runId,
        boolean bypassOnboardingGates,
        boolean suppressExternalOutbox
    ) {
        return enter(runId, bypassOnboardingGates, suppressExternalOutbox, null, false);
    }

    public static Scope enter(
        Long runId,
        boolean bypassOnboardingGates,
        boolean suppressExternalOutbox,
        String forcedVirtualAction,
        boolean forceExternalWait
    ) {
        return enter(
            runId,
            bypassOnboardingGates,
            suppressExternalOutbox,
            forcedVirtualAction,
            forceExternalWait,
            false,
            null
        );
    }

    /**
     * 进入批量压测造票上下文，允许将外部下行 Outbox 暂存为 STAGED 状态并回调压测引擎接管并发发射。
     */
    public static Scope enterLoadTest(
        Long runId,
        boolean bypassOnboardingGates,
        boolean suppressExternalOutbox,
        String forcedVirtualAction,
        boolean forceExternalWait,
        boolean stageOutboxForLoadTest,
        StagedOutboxListener stagedOutboxListener
    ) {
        return enter(
            runId,
            bypassOnboardingGates,
            suppressExternalOutbox,
            forcedVirtualAction,
            forceExternalWait,
            stageOutboxForLoadTest,
            stagedOutboxListener
        );
    }

    private static Scope enter(
        Long runId,
        boolean bypassOnboardingGates,
        boolean suppressExternalOutbox,
        String forcedVirtualAction,
        boolean forceExternalWait,
        boolean stageOutboxForLoadTest,
        StagedOutboxListener stagedOutboxListener
    ) {
        State previous = CURRENT.get();
        CURRENT.set(new State(
            runId,
            bypassOnboardingGates,
            suppressExternalOutbox,
            forcedVirtualAction,
            forceExternalWait,
            stageOutboxForLoadTest,
            stagedOutboxListener
        ));
        return new Scope(previous);
    }

    public static boolean isActive() {
        return CURRENT.get() != null;
    }

    public static Long currentRunId() {
        State state = CURRENT.get();
        return state == null ? null : state.runId;
    }

    public static boolean isBypassOnboardingGates() {
        State state = CURRENT.get();
        return state != null && state.bypassOnboardingGates;
    }

    public static boolean isSuppressExternalOutbox() {
        State state = CURRENT.get();
        return state != null && state.suppressExternalOutbox;
    }

    /**
     * 返回场景造票为内部虚拟步骤指定的强制动作（AUTO_ACCEPT / AUTO_REJECT），为空则遵循默认策略。
     */
    public static String forcedVirtualAction() {
        State state = CURRENT.get();
        return state == null ? null : state.forcedVirtualAction;
    }

    /**
     * 是否要求当前步骤强制停驻为等待外部签收（用于 STOP_BEFORE_LAST_SIGN / WAIT_REAL_EXTERNAL）。
     */
    public static boolean isForceExternalWait() {
        State state = CURRENT.get();
        return state != null && state.forceExternalWait;
    }

    /**
     * 当前线程是否处于压测蓄水捕获模式（新建 Outbox 置为 STAGED 并交由压测引擎并发发射）。
     */
    public static boolean isStageOutboxForLoadTest() {
        State state = CURRENT.get();
        return state != null && state.stageOutboxForLoadTest;
    }

    /**
     * 通知压测引擎已落库一条待发射的 STAGED Outbox 任务。
     */
    public static void notifyStagedOutbox(OutboxRecord outbox, MessageRecord message) {
        State state = CURRENT.get();
        if (state != null && state.stagedOutboxListener != null && outbox != null) {
            state.stagedOutboxListener.onStaged(outbox, message);
        }
    }

    public static final class Scope implements AutoCloseable {
        private final State previous;

        private Scope(State previous) {
            this.previous = previous;
        }

        @Override
        public void close() {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

    private static final class State {
        private final Long runId;
        private final boolean bypassOnboardingGates;
        private final boolean suppressExternalOutbox;
        private final String forcedVirtualAction;
        private final boolean forceExternalWait;
        private final boolean stageOutboxForLoadTest;
        private final StagedOutboxListener stagedOutboxListener;

        private State(
            Long runId,
            boolean bypassOnboardingGates,
            boolean suppressExternalOutbox,
            String forcedVirtualAction,
            boolean forceExternalWait,
            boolean stageOutboxForLoadTest,
            StagedOutboxListener stagedOutboxListener
        ) {
            this.runId = runId;
            this.bypassOnboardingGates = bypassOnboardingGates;
            this.suppressExternalOutbox = suppressExternalOutbox;
            this.forcedVirtualAction = forcedVirtualAction;
            this.forceExternalWait = forceExternalWait;
            this.stageOutboxForLoadTest = stageOutboxForLoadTest;
            this.stagedOutboxListener = stagedOutboxListener;
        }
    }
}
