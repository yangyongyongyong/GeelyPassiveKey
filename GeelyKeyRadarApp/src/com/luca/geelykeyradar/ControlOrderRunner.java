package com.luca.geelykeyradar;

/**
 * 单一车控订单状态机（纯 Java）。
 *
 * 将原本分散在 PassiveKeyService 中的 PendingControl、上锁 6 秒复核（lockDeliveryRetry）、
 * 上锁 6 秒验证（lockVerify）和 3 分钟未确认告警（lockUnconfirmedAlert）收敛进同一状态对象，
 * 确保任意取消/新请求/禁用都能一次清理关联阶段。
 */
final class ControlOrderRunner {

    static final long LOCK_CONFIRMATION_WINDOW_MS = 6_000L;
    static final long LOCK_UNCONFIRMED_ALERT_MS = 180_000L;

    enum Stage {
        IDLE,
        WAIT_DISPATCH,
        WAIT_RETRY,
        WAIT_VERIFY
    }

    enum TickOutcomeKind {
        NONE,
        LOCK_CONFIRMED_IN_RETRY,
        RETRY_BLOCKED,
        RETRY_DUE,
        VERIFY_CONFIRMED,
        VERIFY_TIMEOUT,
        LATE_LOCK_CONFIRMED
    }

    static final class TickOutcome {
        final TickOutcomeKind kind;
        final int requestId;
        final String reason;
        final boolean cachedTokenRetry;

        TickOutcome(TickOutcomeKind kind, int requestId, String reason, boolean cachedTokenRetry) {
            this.kind = kind;
            this.requestId = requestId;
            this.reason = reason == null ? "" : reason;
            this.cachedTokenRetry = cachedTokenRetry;
        }
    }

    private final PendingControl pending = new PendingControl();
    private float pendingSignalDbm = Float.NaN;
    private String lastPendingWaitReason = "";
    private long lastPendingLogAtMs = 0L;

    private Stage stage = Stage.IDLE;
    private boolean retryUsed = false;
    private boolean retryCached = false;
    private long retrySentAtMs = 0L;
    private long retryAtMs = 0L;
    private int retryRequestId = 0;
    private String retryReason = "";

    private long verifyAtMs = 0L;
    private int verifyRequestId = 0;

    private long alertUntilMs = 0L;
    private String alertReason = "";

    /** 返回底层单一待发请求句柄。 */
    PendingControl pending() {
        return pending;
    }

    /** 当前是否处于等待发送的待发队列中。 */
    boolean hasPendingDispatch() {
        return pending.getAction() != PassiveKeyLogic.Action.NONE;
    }

    /** 返回待发动作；无待发请求时为 NONE。 */
    PassiveKeyLogic.Action pendingAction() {
        return pending.getAction();
    }

    /** 返回待发请求创建时间记录的信号强度，用于遥测。 */
    float pendingSignalDbm() {
        return pendingSignalDbm;
    }

    /** 返回最近等待阶段原因，用于导出诊断。 */
    String lastPendingWaitReason() {
        return lastPendingWaitReason;
    }

    /** 当前订单阶段。 */
    Stage stage() {
        return stage;
    }

    /** 是否正在等待旧 token 上锁 6 秒复核。 */
    boolean isRetryPending() {
        return stage == Stage.WAIT_RETRY;
    }

    /** 是否已使用过本轮上锁复核。 */
    boolean isRetryUsed() {
        return retryUsed;
    }

    /** 距离上锁复核触发的剩余毫秒数。 */
    long retryLeftMs(long nowMs) {
        return stage == Stage.WAIT_RETRY ? Math.max(0L, retryAtMs - nowMs) : 0L;
    }

    /** 返回复核原因字段。 */
    String retryReason() {
        return retryReason;
    }

    /** 未确认告警是否仍在展示有效期内。 */
    boolean isAlertActive(long nowMs) {
        return alertUntilMs > 0L && nowMs < alertUntilMs;
    }

    /** 当前已关联的验证请求号。 */
    int verifyRequestId() {
        return verifyRequestId;
    }

    /** 开始新的自动车控订单；自动清空上一轮复核、验证与（同向/解锁）旧告警。 */
    int beginDispatch(PassiveKeyLogic.Action action, float signalDbm, long nowMs) {
        clearRetryState();
        clearVerifyState();
        clearAlertState();
        int seq = pending.begin(action, nowMs);
        pendingSignalDbm = signalDbm;
        lastPendingWaitReason = "";
        lastPendingLogAtMs = 0L;
        stage = Stage.WAIT_DISPATCH;
        return seq;
    }

    /** 用户发起手动控制时取消待发自动请求与遗留复核/告警。 */
    void onManualControlStarting() {
        pending.cancel();
        pendingSignalDbm = Float.NaN;
        clearRetryState();
        clearVerifyState();
        clearAlertState();
        stage = Stage.IDLE;
    }

    /** 取消当前待发自动订单；返回被取消前的动作类型。 */
    PassiveKeyLogic.Action cancelPendingDispatch() {
        PassiveKeyLogic.Action action = pending.getAction();
        pending.cancel();
        pendingSignalDbm = Float.NaN;
        if (stage == Stage.WAIT_DISPATCH) {
            stage = Stage.IDLE;
        }
        return action;
    }

    /** 记录等待阻塞原因，同一原因 5 秒节流。 */
    boolean shouldLogPendingWait(String reason, long nowMs) {
        String safe = reason == null ? "" : reason;
        if (safe.equals(lastPendingWaitReason) && nowMs - lastPendingLogAtMs < 5_000L) {
            return false;
        }
        lastPendingWaitReason = safe;
        lastPendingLogAtMs = nowMs;
        return true;
    }

    /** 发送成功交付官方后完成当前待发槽位，并按策略决定是否进入 6 秒复核。 */
    boolean completeDispatch(int sequence, PassiveKeyLogic.Action action, boolean scheduleRetry,
                             boolean cachedTokenTransport, long nowMs) {
        if (!pending.complete(sequence)) return false;
        pendingSignalDbm = Float.NaN;
        if (action == PassiveKeyLogic.Action.UNLOCK) {
            clearAlertState();
        }
        if (scheduleRetry) {
            stage = Stage.WAIT_RETRY;
            retryUsed = false;
            retryCached = cachedTokenTransport;
            retrySentAtMs = nowMs;
            retryAtMs = nowMs + LockDeliveryPolicy.RETRY_DELAY_MS;
            retryRequestId = sequence;
            retryReason = "STALE_NOTIFICATION_TOKEN";
        } else {
            clearRetryState();
            stage = Stage.IDLE;
        }
        return true;
    }

    /** 补发一次显式上锁后进入 6 秒官方锁态验证窗口。 */
    void scheduleVerification(int requestId, long nowMs) {
        verifyAtMs = nowMs + LOCK_CONFIRMATION_WINDOW_MS;
        verifyRequestId = requestId;
        stage = Stage.WAIT_VERIFY;
    }

    /** 拉起 3 分钟“上锁未确认”告警并结束当前等待阶段。 */
    void raiseAlert(String reason, long nowMs) {
        alertUntilMs = nowMs + LOCK_UNCONFIRMED_ALERT_MS;
        alertReason = reason == null ? "" : reason;
        clearRetryState();
        clearVerifyState();
        stage = Stage.IDLE;
    }

    /** 撤销“上锁未确认”告警；若原本激活则返回 true。 */
    boolean clearAlert() {
        if (alertUntilMs == 0L) return false;
        clearAlertState();
        return true;
    }

    /** 撤销尚未执行的 6 秒复核；返回被取消的请求号（未挂起时返回 0）。 */
    int clearRetry() {
        int id = stage == Stage.WAIT_RETRY ? retryRequestId : 0;
        clearRetryState();
        if (stage == Stage.WAIT_RETRY) {
            stage = hasPendingDispatch() ? Stage.WAIT_DISPATCH : Stage.IDLE;
        }
        return id;
    }

    /** 撤销 6 秒锁态验证窗口；返回是否原本有挂起验证。 */
    boolean clearVerification() {
        if (verifyAtMs == 0L) return false;
        clearVerifyState();
        if (stage == Stage.WAIT_VERIFY) {
            stage = hasPendingDispatch() ? Stage.WAIT_DISPATCH : Stage.IDLE;
        }
        return true;
    }

    /** 清理待发请求记录的瞬时信号强度，供唤醒会话重置调用。 */
    void clearPendingSignal() {
        pendingSignalDbm = Float.NaN;
    }

    /** 服务关闭时彻底归零所有订单、复核、验证与告警状态。 */
    void resetAll() {
        pending.cancel();
        pendingSignalDbm = Float.NaN;
        lastPendingWaitReason = "";
        lastPendingLogAtMs = 0L;
        clearRetryState();
        clearVerifyState();
        clearAlertState();
        stage = Stage.IDLE;
    }

    /**
     * 在主服务 500ms tick 中推进复核、验证与延迟锁态确认；
     * 只返回状态转移决定，实际 Android 通知发送与日志由调用方执行。
     */
    TickOutcome evaluateTick(long nowMs, String lockHint,
                             boolean serviceEnabled, boolean autoLock, boolean identityReady,
                             boolean blocked, boolean officialConnected, boolean signalFresh,
                             float distanceDbm, float lockDbm) {
        if (stage == Stage.WAIT_RETRY) {
            if (LockDeliveryPolicy.hasLockedConfirmation(lockHint)) {
                int reqId = retryRequestId;
                clearRetryState();
                clearVerifyState();
                clearAlertState();
                stage = Stage.IDLE;
                return new TickOutcome(TickOutcomeKind.LOCK_CONFIRMED_IN_RETRY, reqId, "LOCK_CONFIRMED", false);
            }
            if (nowMs < retryAtMs) {
                return new TickOutcome(TickOutcomeKind.NONE, 0, "", false);
            }
            long elapsed = nowMs - retrySentAtMs;
            boolean canRetry = LockDeliveryPolicy.canRetryNow(
                    PassiveKeyLogic.Action.LOCK, retryUsed, serviceEnabled, autoLock,
                    blocked || !identityReady, officialConnected, signalFresh,
                    distanceDbm, lockDbm, lockHint, elapsed, retryCached);
            int reqId = retryRequestId;
            boolean cached = retryCached;
            if (!canRetry) {
                String blockReason = lockRetryBlockReason(serviceEnabled, autoLock, identityReady, blocked,
                        officialConnected, signalFresh, distanceDbm, lockDbm, lockHint,
                        retryUsed, elapsed, cached);
                clearRetryState();
                stage = Stage.IDLE;
                return new TickOutcome(TickOutcomeKind.RETRY_BLOCKED, reqId, blockReason, cached);
            }
            clearRetryState();
            retryUsed = true;
            stage = Stage.IDLE;
            return new TickOutcome(TickOutcomeKind.RETRY_DUE, reqId, "STALE_NOTIFICATION_TOKEN", cached);
        }

        if (stage == Stage.WAIT_VERIFY) {
            if (LockDeliveryPolicy.hasLockedConfirmation(lockHint)) {
                int reqId = verifyRequestId;
                clearVerifyState();
                clearAlertState();
                stage = Stage.IDLE;
                return new TickOutcome(TickOutcomeKind.VERIFY_CONFIRMED, reqId, "LOCK_CONFIRMED", false);
            }
            if (verifyAtMs > 0L && nowMs >= verifyAtMs) {
                int reqId = verifyRequestId;
                clearVerifyState();
                stage = Stage.IDLE;
                return new TickOutcome(TickOutcomeKind.VERIFY_TIMEOUT, reqId, "NO_OFFICIAL_LOCK_CONFIRMATION", false);
            }
        }

        if (alertUntilMs > 0L && LockDeliveryPolicy.hasLockedConfirmation(lockHint)) {
            clearAlertState();
            return new TickOutcome(TickOutcomeKind.LATE_LOCK_CONFIRMED, verifyRequestId, "LATE_LOCK_CONFIRMED", false);
        }
        return new TickOutcome(TickOutcomeKind.NONE, 0, "", false);
    }

    /** 归因上锁复核被跳过的明确原因。 */
    static String lockRetryBlockReason(boolean serviceEnabled, boolean autoLock,
                                       boolean identityReady, boolean blocked, boolean connected,
                                       boolean signalFresh, float distance, float lockDbm,
                                       String lockHint, boolean used, long elapsedMs,
                                       boolean cachedTokenRetry) {
        if (!serviceEnabled) return "SERVICE_DISABLED";
        if (!autoLock) return "AUTO_LOCK_DISABLED";
        if (!identityReady) return "IDENTITY_INCOMPLETE";
        if (blocked) return "DRIVING_OR_CHARGING_BLOCKED";
        if (used) return "RETRY_ALREADY_USED";
        if (elapsedMs < LockDeliveryPolicy.RETRY_DELAY_MS) return "CONFIRMATION_WINDOW";
        if (!connected) return "OFFICIAL_DISCONNECTED";
        if (!signalFresh) return "SIGNAL_STALE";
        if (LockDeliveryPolicy.hasLockedConfirmation(lockHint)) return "LOCK_CONFIRMED";
        if (!Float.isFinite(distance) || !Float.isFinite(lockDbm) || distance > lockDbm) {
            return "NO_LONGER_FAR";
        }
        if (!cachedTokenRetry && !"UNLOCKED".equals(lockHint)) {
            return "LOCK_STATE_UNKNOWN";
        }
        return "NOT_ELIGIBLE";
    }

    /** 返回复核状态诊断字段。 */
    String retryDiagnostic(long nowMs) {
        return "lock_retry_pending=" + isRetryPending()
                + " lock_retry_used=" + retryUsed
                + " lock_retry_left_ms=" + retryLeftMs(nowMs)
                + " lock_retry_reason=" + retryReason;
    }

    private void clearRetryState() {
        retryUsed = false;
        retryCached = false;
        retrySentAtMs = 0L;
        retryAtMs = 0L;
        retryRequestId = 0;
        retryReason = "";
    }

    private void clearVerifyState() {
        verifyAtMs = 0L;
        verifyRequestId = 0;
    }

    private void clearAlertState() {
        alertUntilMs = 0L;
        alertReason = "";
    }
}
