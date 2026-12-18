package com.luca.geelykeyradar;

/**
 * 官方通知栏钥匙状态的不可变快照（纯 Java）。
 *
 * 将原本散落在 KeyNotificationBridgeService 的数十个 static volatile 字段收拢为单一原子快照，
 * 每次通知解析、移除或监听断开都整份替换，消除“部分字段已清、部分字段残留”的半更新 bug。
 */
final class OfficialKeySnapshot {

    /** 单个通知按钮的不可变句柄快照（View / PendingIntent 以泛型引用保留，避免纯 Java 依赖 Android 类）。 */
    static final class ButtonToken {
        static final ButtonToken NONE = new ButtonToken(null, null, 0L, "none");

        final Object viewRef;
        final Object piRef;
        final long capturedAtMs;
        final String piKind;

        ButtonToken(Object viewRef, Object piRef, long capturedAtMs, String piKind) {
            this.viewRef = viewRef;
            this.piRef = piRef;
            this.capturedAtMs = capturedAtMs;
            this.piKind = piKind == null || piKind.isEmpty() ? "none" : piKind;
        }

        /** 当前 token 是否包含至少一个可触发目标（View 或 PendingIntent）。 */
        boolean isAvailable() {
            return viewRef != null || piRef != null;
        }

        /** 当前通知内刚捕获到的新鲜按钮（capturedAtMs > 0）。 */
        boolean isCurrentAvailable() {
            return capturedAtMs > 0L && isAvailable();
        }

        /** 输出按钮来源简写，保持日志字段格式稳定。 */
        String buttonLabel() {
            if (piRef != null) return "PI";
            if (viewRef != null) return "VIEW";
            return "NONE";
        }
    }

    /** 当前通知按钮与历史备用 token 的年龄快照，供发送前门控和日志使用。 */
    static final class ControlTokenStatus {
        final boolean currentAvailable;
        final boolean fallbackAvailable;
        final long currentAgeMs;
        final long fallbackAgeMs;
        final long notificationAgeMs;

        ControlTokenStatus(boolean currentAvailable, boolean fallbackAvailable,
                           long currentAgeMs, long fallbackAgeMs, long notificationAgeMs) {
            this.currentAvailable = currentAvailable;
            this.fallbackAvailable = fallbackAvailable;
            this.currentAgeMs = currentAgeMs;
            this.fallbackAgeMs = fallbackAgeMs;
            this.notificationAgeMs = notificationAgeMs;
        }

        /** 输出与既有日志兼容的 token 诊断字段。 */
        String diagnostic() {
            return "notification_current=" + currentAvailable
                    + " notification_current_age_ms=" + currentAgeMs
                    + " notification_fallback=" + fallbackAvailable
                    + " notification_fallback_age_ms=" + fallbackAgeMs
                    + " notification_snapshot_age_ms=" + notificationAgeMs;
        }
    }

    static final long PARK_STATUS_FRESH_MS = 90_000L;

    static final OfficialKeySnapshot EMPTY = new OfficialKeySnapshot(
            false, false, "", false, false,
            ButtonToken.NONE, ButtonToken.NONE, ButtonToken.NONE, ButtonToken.NONE,
            "", 0L, "", 0L,
            "等待解析吉利银河通知栏...", "NO_NOTIFICATION", 0L);

    final boolean listenerConnected;
    final boolean notificationPresent;
    final String officialPackage;
    final boolean bleConnected;
    final boolean gattAuthReady;
    final ButtonToken currentUnlock;
    final ButtonToken currentLock;
    final ButtonToken fallbackUnlock;
    final ButtonToken fallbackLock;
    final String parkStatus;
    final long parkStatusAtMs;
    final String lockHint;
    final long lockHintAtMs;
    final String buttonCaptureDiag;
    final String parseDiagnostic;
    final long lastUpdateTimestampMs;

    OfficialKeySnapshot(boolean listenerConnected, boolean notificationPresent,
                        String officialPackage, boolean bleConnected, boolean gattAuthReady,
                        ButtonToken currentUnlock, ButtonToken currentLock,
                        ButtonToken fallbackUnlock, ButtonToken fallbackLock,
                        String parkStatus, long parkStatusAtMs,
                        String lockHint, long lockHintAtMs,
                        String buttonCaptureDiag, String parseDiagnostic,
                        long lastUpdateTimestampMs) {
        this.listenerConnected = listenerConnected;
        this.notificationPresent = notificationPresent;
        this.officialPackage = officialPackage == null ? "" : officialPackage;
        this.bleConnected = bleConnected;
        this.gattAuthReady = gattAuthReady;
        this.currentUnlock = currentUnlock == null ? ButtonToken.NONE : currentUnlock;
        this.currentLock = currentLock == null ? ButtonToken.NONE : currentLock;
        this.fallbackUnlock = fallbackUnlock == null ? ButtonToken.NONE : fallbackUnlock;
        this.fallbackLock = fallbackLock == null ? ButtonToken.NONE : fallbackLock;
        this.parkStatus = parkStatus == null ? "" : parkStatus;
        this.parkStatusAtMs = parkStatusAtMs;
        this.lockHint = lockHint == null ? "" : lockHint;
        this.lockHintAtMs = lockHintAtMs;
        this.buttonCaptureDiag = buttonCaptureDiag == null ? "" : buttonCaptureDiag;
        this.parseDiagnostic = parseDiagnostic == null ? "" : parseDiagnostic;
        this.lastUpdateTimestampMs = lastUpdateTimestampMs;
    }

    /** 官方通知与系统蓝牙同时可用，或 GATT 已确认鉴权完成。 */
    boolean isOfficialConnected(boolean bluetoothEnabled) {
        if (!bluetoothEnabled) return false;
        if (gattAuthReady) return true;
        return bleConnected && notificationPresent;
    }

    /** 返回是否满足底层直接尝试车控的基本状态。 */
    boolean isReadyForDispatch() {
        return gattAuthReady || (listenerConnected && bleConnected && notificationPresent);
    }

    /** 只要求当前动作对应的按钮（当前或历史备用）可用。 */
    boolean hasControlIntent(PassiveKeyLogic.Action action) {
        if (!gattAuthReady && (!bleConnected || !notificationPresent)) return false;
        if (action == PassiveKeyLogic.Action.UNLOCK) {
            return currentUnlock.isAvailable() || fallbackUnlock.isAvailable();
        }
        if (action == PassiveKeyLogic.Action.LOCK) {
            return currentLock.isAvailable() || fallbackLock.isAvailable();
        }
        return false;
    }

    /** 当前可见通知是否仍提供该动作按钮；历史缓存不能冒充当前按钮。 */
    boolean hasCurrentControlIntent(PassiveKeyLogic.Action action) {
        if (action == PassiveKeyLogic.Action.UNLOCK) return currentUnlock.isCurrentAvailable();
        if (action == PassiveKeyLogic.Action.LOCK) return currentLock.isCurrentAvailable();
        return false;
    }

    /** 当前是否存在任意新鲜捕获的解闭锁按钮。 */
    boolean hasAnyCurrentControlIntent() {
        return currentUnlock.isCurrentAvailable() || currentLock.isCurrentAvailable();
    }

    /** 兼容旧汇总判断：当前通知是否同时捕获了解锁与上锁句柄。 */
    boolean hasBothCurrentTokens() {
        return currentUnlock.isAvailable() && currentLock.isAvailable();
    }

    /** 计算指定动作的当前按钮与历史备用 token 年龄。 */
    ControlTokenStatus controlTokenStatus(PassiveKeyLogic.Action action, long nowMonoMs,
                                          long nowWallMs, long notificationPostWallMs) {
        boolean current = hasCurrentControlIntent(action);
        ButtonToken fallbackToken = action == PassiveKeyLogic.Action.UNLOCK ? fallbackUnlock : fallbackLock;
        ButtonToken currentToken = action == PassiveKeyLogic.Action.UNLOCK ? currentUnlock : currentLock;
        long currentAt = currentToken.capturedAtMs;
        long fallbackAt = fallbackToken.capturedAtMs;
        long notificationAge = notificationPostWallMs <= 0L || nowWallMs <= 0L
                ? -1L : Math.max(0L, nowWallMs - notificationPostWallMs);
        return new ControlTokenStatus(current, fallbackToken.isAvailable(),
                tokenAge(nowMonoMs, currentAt), tokenAge(nowMonoMs, fallbackAt), notificationAge);
    }

    /** 是否观测到明确行驶中且仍在 90 秒有效期内。 */
    boolean isDriving(long nowMonoMs) {
        return "行驶中".equals(parkStatus)
                && parkStatusAtMs > 0L
                && nowMonoMs >= parkStatusAtMs
                && (nowMonoMs - parkStatusAtMs) < PARK_STATUS_FRESH_MS;
    }

    /** 更新监听绑定状态；断线时保留清理接口与可复原语义。 */
    OfficialKeySnapshot withListenerConnected(boolean connected) {
        if (this.listenerConnected == connected) return this;
        return new OfficialKeySnapshot(connected, notificationPresent, officialPackage,
                bleConnected, gattAuthReady, currentUnlock, currentLock,
                fallbackUnlock, fallbackLock, parkStatus, parkStatusAtMs,
                lockHint, lockHintAtMs, buttonCaptureDiag, parseDiagnostic, lastUpdateTimestampMs);
    }

    /** 更新 GATT 鉴权就绪状态，不改写其他通知解析字段。 */
    OfficialKeySnapshot withGattAuthReady(boolean ready) {
        if (this.gattAuthReady == ready) return this;
        return new OfficialKeySnapshot(listenerConnected, notificationPresent, officialPackage,
                bleConnected, ready, currentUnlock, currentLock,
                fallbackUnlock, fallbackLock, parkStatus, parkStatusAtMs,
                lockHint, lockHintAtMs, buttonCaptureDiag, parseDiagnostic, lastUpdateTimestampMs);
    }

    /** 清空通知状态；clearHistoricalFallback=true 时一并丢弃已失效进程留下的备用按钮。 */
    OfficialKeySnapshot cleared(boolean keepListenerConnected, boolean clearHistoricalFallback) {
        ButtonToken nextFallbackUnlock = clearHistoricalFallback ? ButtonToken.NONE : fallbackUnlock;
        ButtonToken nextFallbackLock = clearHistoricalFallback ? ButtonToken.NONE : fallbackLock;
        String diag = nextFallbackUnlock.isAvailable()
                ? "当前通知未就绪（缓存官方按钮可用）" : "官方钥匙通知未就绪";
        return new OfficialKeySnapshot(keepListenerConnected, false, "", false, gattAuthReady,
                ButtonToken.NONE, ButtonToken.NONE, nextFallbackUnlock, nextFallbackLock,
                parkStatus, parkStatusAtMs, "", 0L, diag, "CLEARED", lastUpdateTimestampMs);
    }

    /** 根据当前与备用按钮拼装界面展示的诊断文案。 */
    static String buildButtonCaptureDiag(boolean connected, ButtonToken curUnlock, ButtonToken fbUnlock,
                                         ButtonToken curLock, ButtonToken fbLock) {
        return String.format(java.util.Locale.ROOT,
                "通知栏状态=%s | 解锁按钮=%s | 上锁按钮=%s",
                connected ? "已连接" : "未连接",
                buttonDiagPart(curUnlock, fbUnlock),
                buttonDiagPart(curLock, fbLock));
    }

    private static String buttonDiagPart(ButtonToken current, ButtonToken fallback) {
        if (current != null && current.piRef != null) return "PI已捕获";
        if (current != null && current.viewRef != null) return "View已就绪";
        if (fallback != null && fallback.isAvailable()) return "缓存可用";
        return "待连接捕获";
    }

    /** 未观测时间输出 -1，避免把恢复出来的未知年龄当成刚刚捕获。 */
    static long tokenAge(long nowMs, long capturedAtMs) {
        return capturedAtMs <= 0L ? -1L : Math.max(0L, nowMs - capturedAtMs);
    }
}
