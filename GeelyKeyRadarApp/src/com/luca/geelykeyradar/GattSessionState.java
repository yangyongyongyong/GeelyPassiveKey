package com.luca.geelykeyradar;

/**
 * GATT 连接态测距与 DK1.5 鉴权观察状态机（纯 Java）。
 *
 * 将原本分散在 PassiveKeyService 中的二十余个 GATT/Auth 字段收敛到单一状态机，
 * 严格约束 IDLE / AUTH_OBSERVING / RSSI_POLLING 阶段转换与超时、自触发回声保护。
 */
final class GattSessionState {

    static final long RETRY_MS = 4_500L;
    static final long CONNECT_TIMEOUT_MS = 3_500L;
    static final long AUTH_OBSERVE_TIMEOUT_MS = 7_000L;
    static final long SELF_CLOSE_ECHO_GUARD_MS = 5_000L;
    static final long SIGNAL_EXPIRE_MS = 6_000L;

    enum Mode {
        IDLE,
        AUTH_OBSERVING,
        RSSI_POLLING
    }

    enum ReadOutcome {
        IGNORED,
        STALE,
        SUCCESS,
        ERROR
    }

    private Mode mode = Mode.IDLE;
    private boolean connected = false;
    private int attemptId = 0;
    private int lastStatus = -1;
    private String lastPriority = "DEFAULT";
    private int lastReadStatus = -1;
    private long lastRssiAtMs = 0L;
    private long lastReadRequestedAtMs = 0L;
    private boolean readPending = false;
    private long lastAttemptAtMs = 0L;
    private long lastSelfCloseAtMs = 0L;
    private String lastSelfAddress = "";

    private boolean authNotifyReady = false;
    private boolean authSuccessObserved = false;
    private String authAddress = "";
    private long authStartedAtMs = 0L;
    private long authSuccessAtMs = 0L;
    private int lastNotifyCmdId = -1;
    private long lastNotifyCmdAtMs = 0L;
    private long lastApproachLockNotifyAtMs = 0L;

    /** 开始一次旁路 DK1.5 鉴权观察连接，返回递增后的尝试号。 */
    int beginAuthObserve(String address, long nowMs) {
        String safe = address == null ? "" : address;
        mode = Mode.AUTH_OBSERVING;
        connected = false;
        readPending = false;
        authNotifyReady = false;
        authSuccessObserved = false;
        authSuccessAtMs = 0L;
        authAddress = safe;
        authStartedAtMs = nowMs;
        lastSelfAddress = safe;
        lastAttemptAtMs = nowMs;
        attemptId++;
        return attemptId;
    }

    /** 开始一次正常连接态 RSSI 挂载连接，返回递增后的尝试号。 */
    int beginRssiConnect(String address, long nowMs) {
        String safe = address == null ? "" : address;
        mode = Mode.RSSI_POLLING;
        connected = false;
        readPending = false;
        authNotifyReady = false;
        lastSelfAddress = safe;
        lastAttemptAtMs = nowMs;
        attemptId++;
        return attemptId;
    }

    /** 记录底层连接成功，清零旧样本与在途读请求标记。 */
    void onConnected(int status) {
        lastStatus = status;
        connected = true;
        lastRssiAtMs = 0L;
        readPending = false;
    }

    /** 更新最近一次系统状态回调值（用于断连/失败诊断）。 */
    void recordStatus(int status) {
        lastStatus = status;
    }

    /** 记录 CCCD 写入完成后的通知监听就绪状态。 */
    void onAuthNotifyReady(boolean ready) {
        authNotifyReady = ready;
    }

    /** 记录收到的明文帧头命令号与时间；原生靠近落锁同步更新专门时间戳。 */
    void onNotifyFrame(int cmdId, boolean approachLock, long nowMs) {
        lastNotifyCmdId = cmdId;
        lastNotifyCmdAtMs = nowMs;
        if (approachLock) {
            lastApproachLockNotifyAtMs = nowMs;
        }
    }

    /** 判断当前 cmdId=5 帧是否属于本次观察目标且尚未消费。 */
    boolean canAcceptAuthSuccess(String deviceAddress) {
        if (authSuccessObserved) return false;
        if (!VehicleLearningState.hasAddress(authAddress) || deviceAddress == null) return false;
        return deviceAddress.equalsIgnoreCase(authAddress);
    }

    /** 确认 cmdId=5 鉴权完成，结束观察阶段并允许切换到 RSSI 轮询。 */
    void onAuthSuccess(long nowMs) {
        authSuccessObserved = true;
        authSuccessAtMs = nowMs;
        authNotifyReady = false;
        if (mode == Mode.AUTH_OBSERVING) {
            mode = connected ? Mode.RSSI_POLLING : Mode.IDLE;
        }
    }

    /** 从鉴权观察晋升到同一 GATT 客户端的 RSSI 轮询。 */
    void promoteToRssi(long nowMs) {
        if (mode == Mode.AUTH_OBSERVING) {
            mode = connected ? Mode.RSSI_POLLING : Mode.IDLE;
        }
        authNotifyReady = false;
        if (connected) {
            lastAttemptAtMs = nowMs;
            readPending = false;
        }
    }

    /** 清除鉴权观察会话状态；返回清理前是否正处于观察阶段。 */
    boolean clearAuthObservation() {
        boolean wasActive = mode == Mode.AUTH_OBSERVING;
        if (mode == Mode.AUTH_OBSERVING) {
            mode = connected ? Mode.RSSI_POLLING : Mode.IDLE;
        }
        authNotifyReady = false;
        authSuccessObserved = false;
        authAddress = "";
        authStartedAtMs = 0L;
        return wasActive;
    }

    /** 开启新的接近唤醒会话时重置单次 cmdId=5 成功标记。 */
    void resetAuthSuccessFlag() {
        authSuccessObserved = false;
    }

    /** 标记即将发起 readRemoteRssi 请求。 */
    void beginReadRequest(long nowMs) {
        lastReadRequestedAtMs = nowMs;
        readPending = true;
    }

    /** 标记本次 readRemoteRssi 是否成功入队。 */
    void setReadPending(boolean pending) {
        readPending = pending;
    }

    /** 处理 readRemoteRssi 回调，区分忽略、过期、有效样本与失败。 */
    ReadOutcome onReadResponse(boolean sameGatt, boolean serviceActive,
                              int status, int rssi, boolean gattSuccess, long nowMs) {
        if (!sameGatt || !connected || !serviceActive || !readPending) {
            return ReadOutcome.IGNORED;
        }
        readPending = false;
        lastReadStatus = status;
        if ((nowMs - lastReadRequestedAtMs) > PassiveKeyLogic.SIGNAL_STALE_MS) {
            return ReadOutcome.STALE;
        }
        if (gattSuccess && rssi > -105 && rssi < 0) {
            lastRssiAtMs = nowMs;
            return ReadOutcome.SUCCESS;
        }
        return ReadOutcome.ERROR;
    }

    /** 连接尚未成功建立即失败时复位到 IDLE，不误记自关闭回声时间戳。 */
    void resetToIdleWithoutCloseEcho() {
        connected = false;
        readPending = false;
        lastRssiAtMs = 0L;
        mode = Mode.IDLE;
        authNotifyReady = false;
    }

    /** 关闭当前 GATT 通道时统一复位连接态并记下自关闭防回声时间。 */
    void onClose(long nowMs) {
        connected = false;
        readPending = false;
        lastRssiAtMs = 0L;
        lastSelfCloseAtMs = nowMs;
        mode = Mode.IDLE;
        authNotifyReady = false;
    }

    /** 官方断开时允许立即重挂下一轮 GATT，清零重试冷却起点。 */
    void resetAttemptCooldown() {
        lastAttemptAtMs = 0L;
    }

    /** 更新当前链路连接优先级记录。 */
    void setLastPriority(String priority) {
        lastPriority = priority == null ? "DEFAULT" : priority;
    }

    /** 返回最近一次链路优先级记录。 */
    String lastPriority() {
        return lastPriority;
    }

    /** 忽略本应用刚主动关闭后 5 秒内的同地址 GATT 连接回声广播。 */
    boolean shouldBypassSelfEcho(String addr, long nowMs) {
        if (addr == null || lastSelfAddress.isEmpty() || lastSelfCloseAtMs <= 0L) return false;
        return addr.equalsIgnoreCase(lastSelfAddress)
                && nowMs >= lastSelfCloseAtMs
                && (nowMs - lastSelfCloseAtMs) < SELF_CLOSE_ECHO_GUARD_MS;
    }

    /** 连接态 RSSI 超过 6 秒无进度时触发重建。 */
    boolean isRssiStalled(long nowMs) {
        if (!connected || mode == Mode.AUTH_OBSERVING) return false;
        long lastProgress = Math.max(lastRssiAtMs, lastAttemptAtMs);
        return (nowMs - lastProgress) > SIGNAL_EXPIRE_MS;
    }

    /** 是否仍处于 4.5 秒连接尝试冷却期内。 */
    boolean isConnectRetryCooling(long nowMs) {
        return lastAttemptAtMs > 0L && nowMs >= lastAttemptAtMs && (nowMs - lastAttemptAtMs) < RETRY_MS;
    }

    /** 连接态 RSSI 是否新鲜有效（不超时）。 */
    boolean isRssiFresh(long nowMs) {
        return connected && lastRssiAtMs > 0L
                && nowMs >= lastRssiAtMs
                && (nowMs - lastRssiAtMs) <= PassiveKeyLogic.SIGNAL_STALE_MS;
    }

    /** 当前是否处于旁路鉴权观察阶段。 */
    boolean isAuthObserving() {
        return mode == Mode.AUTH_OBSERVING;
    }

    /** 当前连接是否已建立。 */
    boolean isConnected() {
        return connected;
    }

    /** 是否已观测到 cmdId=5 鉴权完成。 */
    boolean isAuthSuccessObserved() {
        return authSuccessObserved;
    }

    /** 是否已开启通知特征等待鉴权帧。 */
    boolean isAuthNotifyReady() {
        return authNotifyReady;
    }

    /** 当前在途读 RSSI 请求是否尚未返回。 */
    boolean isReadPending() {
        return readPending;
    }

    /** 返回正在观察鉴权的地址。 */
    String authAddress() {
        return authAddress;
    }

    /** 返回最近尝试挂载/连接的目标地址。 */
    String lastSelfAddress() {
        return lastSelfAddress;
    }

    /** 返回鉴权观察开始时间。 */
    long authStartedAtMs() {
        return authStartedAtMs;
    }

    /** 返回当前累积的尝试序号。 */
    int attemptId() {
        return attemptId;
    }

    /** 返回给 UI 显示的鉴权观察阶段标签。 */
    String authObserverLabel() {
        if (authSuccessObserved) return "CMD5_OBSERVED";
        if (authNotifyReady) return "NOTIFY_READY";
        if (mode == Mode.AUTH_OBSERVING) return "OBSERVING";
        return "IDLE";
    }

    /** 输出与既有日志兼容的 GATT 诊断快照。 */
    String diagnostic(boolean hasActiveGatt, String addrFingerprint, long nowMs) {
        String safeId = addrFingerprint == null || addrFingerprint.isEmpty() ? "none" : addrFingerprint;
        return "gatt_attempt=" + attemptId
                + " gatt_active=" + hasActiveGatt
                + " gatt_connected=" + connected
                + " gatt_addr_id=" + safeId
                + " gatt_attempt_age_ms=" + age(nowMs, lastAttemptAtMs)
                + " gatt_status=" + lastStatus
                + " auth_observe=" + authObserverLabel()
                + " auth_cmd5_age_ms=" + age(nowMs, authSuccessAtMs)
                + " notify_cmd=" + lastNotifyCmdId
                + " notify_age_ms=" + age(nowMs, lastNotifyCmdAtMs)
                + " approach_lock_notify_age_ms=" + age(nowMs, lastApproachLockNotifyAtMs)
                + " read_pending=" + readPending
                + " read_request_age_ms=" + age(nowMs, lastReadRequestedAtMs)
                + " read_success_age_ms=" + age(nowMs, lastRssiAtMs)
                + " read_status=" + lastReadStatus;
    }

    /** 计算单调耗时，未观测起点输出 -1。 */
    private static long age(long nowMs, long observedAtMs) {
        return observedAtMs <= 0L || nowMs < observedAtMs ? -1L : (nowMs - observedAtMs);
    }
}
