package com.luca.geelykeyradar;

/** 验证单一车控订单状态机（WAIT_DISPATCH -> WAIT_RETRY -> WAIT_VERIFY -> ALERT）的全链路流转。 */
public final class ControlOrderRunnerTest {

    /** 运行全部 ControlOrderRunner 单元测试。 */
    public static void main(String[] args) {
        fullRetryVerifyAndLateConfirmFlow();
        retryConfirmedEarlyInWindow();
        retryBlockedWhenNoLongerFar();
        manualAndNewDispatchResetPreviousStages();
        pendingWaitThrottleAndResetAll();
        System.out.println("ControlOrderRunnerTest passed");
    }

    /** 完整流转：待发 -> 6 秒复核到期补发 -> 6 秒验证超时拉起告警 -> 延迟回执自动撤销告警。 */
    private static void fullRetryVerifyAndLateConfirmFlow() {
        ControlOrderRunner runner = new ControlOrderRunner();
        int seq = runner.beginDispatch(PassiveKeyLogic.Action.LOCK, -88.0f, 1_000L);
        check(runner.stage() == ControlOrderRunner.Stage.WAIT_DISPATCH, "创建订单后应处于 WAIT_DISPATCH");
        check(runner.hasPendingDispatch() && runner.pendingAction() == PassiveKeyLogic.Action.LOCK, "应记录待发上锁动作");
        check(Float.compare(runner.pendingSignalDbm(), -88.0f) == 0, "应记录创建时的信号强度");

        check(runner.pending().claimAttempt(1_000L, true), "应能领取发送机会");
        check(runner.completeDispatch(seq, PassiveKeyLogic.Action.LOCK, true, true, 1_500L), "完成分发后应进入 WAIT_RETRY");
        check(!runner.hasPendingDispatch(), "分发完成后待发槽位应清空");
        check(runner.stage() == ControlOrderRunner.Stage.WAIT_RETRY && runner.isRetryPending(), "应进入 6 秒复核等待");
        check(runner.retryLeftMs(4_500L) == 3_000L, "复核剩余时间应准确");

        ControlOrderRunner.TickOutcome beforeDue = runner.evaluateTick(
                7_499L, "UNKNOWN", true, true, true, false, true, true, -88.0f, -84.0f);
        check(beforeDue.kind == ControlOrderRunner.TickOutcomeKind.NONE, "未满 6 秒不得提前补发");

        ControlOrderRunner.TickOutcome due = runner.evaluateTick(
                7_500L, "UNKNOWN", true, true, true, false, true, true, -88.0f, -84.0f);
        check(due.kind == ControlOrderRunner.TickOutcomeKind.RETRY_DUE, "满 6 秒仍远场未确认应触发唯一补发");
        check(due.requestId == seq && due.cachedTokenRetry, "补发事件应携带原请求号与缓存标志");
        check(runner.isRetryUsed() && !runner.isRetryPending(), "补发后应标记已用并结束 WAIT_RETRY");

        runner.scheduleVerification(seq, 7_600L);
        check(runner.stage() == ControlOrderRunner.Stage.WAIT_VERIFY, "补发后应进入 WAIT_VERIFY");
        ControlOrderRunner.TickOutcome verifyTimeout = runner.evaluateTick(
                13_600L, "UNKNOWN", true, true, true, false, true, true, -88.0f, -84.0f);
        check(verifyTimeout.kind == ControlOrderRunner.TickOutcomeKind.VERIFY_TIMEOUT, "满 6 秒仍无回执应触发验证超时");

        runner.raiseAlert(verifyTimeout.reason, 13_600L);
        check(runner.stage() == ControlOrderRunner.Stage.IDLE, "拉起告警后订单阶段应归于 IDLE");
        check(runner.isAlertActive(13_600L) && runner.isAlertActive(193_599L), "3 分钟内告警应处于激活状态");
        check(!runner.isAlertActive(193_600L), "超过 3 分钟后告警自动过期");

        ControlOrderRunner.TickOutcome lateConfirm = runner.evaluateTick(
                20_000L, "LOCKED", true, true, true, false, true, true, -88.0f, -84.0f);
        check(lateConfirm.kind == ControlOrderRunner.TickOutcomeKind.LATE_LOCK_CONFIRMED, "延迟收到 LOCKED 必须撤销告警");
        check(!runner.isAlertActive(20_000L), "延迟确认后告警应立即清除");
    }

    /** 6 秒等待复核期间如收到官方 LOCKED 确认，应直接确认并取消后续补发。 */
    private static void retryConfirmedEarlyInWindow() {
        ControlOrderRunner runner = new ControlOrderRunner();
        int seq = runner.beginDispatch(PassiveKeyLogic.Action.LOCK, -86.0f, 1_000L);
        runner.pending().claimAttempt(1_000L, true);
        runner.completeDispatch(seq, PassiveKeyLogic.Action.LOCK, true, true, 1_100L);

        ControlOrderRunner.TickOutcome confirmed = runner.evaluateTick(
                2_500L, "LOCKED", true, true, true, false, true, true, -86.0f, -84.0f);
        check(confirmed.kind == ControlOrderRunner.TickOutcomeKind.LOCK_CONFIRMED_IN_RETRY, "窗口内收到 LOCKED 应立刻确认");
        check(confirmed.requestId == seq, "确认事件应携带原请求号");
        check(runner.stage() == ControlOrderRunner.Stage.IDLE && !runner.isRetryPending(), "确认后阶段应回到 IDLE");
    }

    /** 复核到期时若人已走近车旁（不再远场），必须拦截补发并归因 NO_LONGER_FAR。 */
    private static void retryBlockedWhenNoLongerFar() {
        ControlOrderRunner runner = new ControlOrderRunner();
        int seq = runner.beginDispatch(PassiveKeyLogic.Action.LOCK, -88.0f, 1_000L);
        runner.pending().claimAttempt(1_000L, true);
        runner.completeDispatch(seq, PassiveKeyLogic.Action.LOCK, true, true, 1_000L);

        ControlOrderRunner.TickOutcome blocked = runner.evaluateTick(
                7_000L, "UNKNOWN", true, true, true, false, true, true, -70.0f, -84.0f);
        check(blocked.kind == ControlOrderRunner.TickOutcomeKind.RETRY_BLOCKED, "走近车旁后不得补发上锁");
        check("NO_LONGER_FAR".equals(blocked.reason), "拦截原因应为 NO_LONGER_FAR");
        check(runner.stage() == ControlOrderRunner.Stage.IDLE && !runner.isRetryPending(), "拦截后应清空复核等待");
    }

    /** 手动控制抢占或新一轮自动请求，必须立即撤销遗留待发、复核、验证与告警。 */
    private static void manualAndNewDispatchResetPreviousStages() {
        ControlOrderRunner runner = new ControlOrderRunner();
        int seq1 = runner.beginDispatch(PassiveKeyLogic.Action.LOCK, -88.0f, 1_000L);
        runner.pending().claimAttempt(1_000L, true);
        runner.completeDispatch(seq1, PassiveKeyLogic.Action.LOCK, true, true, 1_000L);
        runner.scheduleVerification(seq1, 2_000L);
        runner.raiseAlert("NO_OFFICIAL_LOCK_CONFIRMATION", 8_000L);
        check(runner.isAlertActive(9_000L), "告警应激活");

        runner.beginDispatch(PassiveKeyLogic.Action.UNLOCK, -62.0f, 10_000L);
        check(!runner.isAlertActive(10_000L), "新订单启动必须清空旧告警");
        check(runner.stage() == ControlOrderRunner.Stage.WAIT_DISPATCH, "新订单应处于 WAIT_DISPATCH");

        runner.onManualControlStarting();
        check(!runner.hasPendingDispatch(), "手动控制必须撤销待发自动请求");
        check(runner.stage() == ControlOrderRunner.Stage.IDLE, "手动控制后状态机应回到 IDLE");
        check(Float.isNaN(runner.pendingSignalDbm()), "手动控制后待发信号强度应清空");
    }

    /** 验证等待原因 5 秒节流、取消待发与彻底 resetAll 归零。 */
    private static void pendingWaitThrottleAndResetAll() {
        ControlOrderRunner runner = new ControlOrderRunner();
        runner.beginDispatch(PassiveKeyLogic.Action.UNLOCK, -65.0f, 1_000L);
        check(runner.shouldLogPendingWait("WAIT_OFFICIAL", 1_000L), "首次等待原因应允许记录");
        check(!runner.shouldLogPendingWait("WAIT_OFFICIAL", 5_999L), "5 秒内相同等待原因应节流");
        check(runner.shouldLogPendingWait("WAIT_OFFICIAL", 6_000L), "满 5 秒应允许再次记录");
        check(runner.shouldLogPendingWait("WAIT_BUTTON", 6_100L), "等待原因切换应立即允许记录");
        check("WAIT_BUTTON".equals(runner.lastPendingWaitReason()), "应保留最近一次等待原因");

        PassiveKeyLogic.Action cancelled = runner.cancelPendingDispatch();
        check(cancelled == PassiveKeyLogic.Action.UNLOCK, "cancelPendingDispatch 应返回被取消动作");
        check(!runner.hasPendingDispatch() && runner.stage() == ControlOrderRunner.Stage.IDLE, "取消后应回到 IDLE");

        runner.raiseAlert("RETRY_NOT_SENT", 7_000L);
        runner.resetAll();
        check(!runner.isAlertActive(7_000L), "resetAll 必须清空告警");
        check("".equals(runner.lastPendingWaitReason()), "resetAll 必须清空等待原因");
        check(runner.retryDiagnostic(7_000L).contains("lock_retry_pending=false"), "resetAll 后诊断应复位");
    }

    /** 断言失败时抛出带语义说明的错误。 */
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
