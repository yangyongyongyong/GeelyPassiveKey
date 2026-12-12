package com.luca.geelykeyradar;

/** 系统级辅助扫描/伴生设备的纯逻辑边界，避免把后台冻结修复误变成主车控路径。 */
final class CompanionAuxPolicy {
    /** 避开 Android ScanManager 30 分钟连续扫描降级阈值；无回调满 25 分钟自动刷新一次。 */
    static final long MAX_STALE_AUX_SCAN_MS = 25 * 60 * 1000L;
    /** 亮屏/解锁硬恢复时，若系统代扫已启动满 10 分钟且近期无回调，一并刷新保活。 */
    static final long INTERACTIVE_AUX_REFRESH_AGE_MS = 10 * 60 * 1000L;

    private CompanionAuxPolicy() {
    }

    /** 系统代扫只在服务本应运行、蓝牙可用、有权限且不在兼容抓包时作为第二路输入。 */
    static boolean shouldStartSystemScan(boolean serviceEnabled, boolean bluetoothOn,
                                         boolean permissionGranted, boolean compatibilityCapture) {
        return serviceEnabled && bluetoothOn && permissionGranted && !compatibilityCapture;
    }

    /** 伴生设备关联需要 Android 12+ 且系统声明支持 CDM。 */
    static boolean canAssociate(int sdkInt, boolean featureAvailable) {
        return sdkInt >= 31 && featureAvailable;
    }

    /** 只有已关联且服务开启时才请求系统观察出现事件。 */
    static boolean shouldObservePresence(int sdkInt, boolean associated, boolean serviceEnabled) {
        return sdkInt >= 31 && associated && serviceEnabled;
    }

    /** Android 16 起用 associationId 观察 presence，旧系统仍用地址字符串。 */
    static boolean usesAssociationIdObservation(int sdkInt, int associationId) {
        return sdkInt >= 36 && associationId >= 0;
    }

    /** 伴生设备出现事件只用于唤醒/恢复，不直接产生解锁或上锁。 */
    static boolean isPresenceWakeOnly(boolean associated) {
        return associated;
    }

    /** 系统代扫仅作为主扫描停滞时的兜底唤醒输入，固定用 AGGRESSIVE，避免首包被 STICKY 扣留。 */
    static boolean forceAggressiveSystemAuxMatchMode() {
        return true;
    }

    /**
     * 兼容旧签名的单连接态判定：连接态时仅在主 ScanCallback 停滞超过 3 秒后接管，
     * 避免双路抢占同一 ScanResult 去重槽位影响滤波采样。
     */
    static boolean shouldProcessAuxResults(boolean primaryScanning, long lastPrimaryCallbackAtMs,
                                           long nowMonoMs, long activeCallbackGraceMs) {
        return shouldProcessAuxResults(true, false, primaryScanning,
                lastPrimaryCallbackAtMs, nowMonoMs, activeCallbackGraceMs);
    }

    /**
     * 未连接车辆（靠近找车阶段）放开系统代扫直通：部分 ROM 会把后台主 ScanCallback 降级为
     * LOW_POWER（5 秒窗口），而 PendingIntent 系统代扫仍运行在 LOW_LATENCY；两路靠
     * VehicleTargetSelector 按 (MAC, seenAtNanos) 纳秒去重，不会制造重复唤醒或丢样本。
     * 已连接车辆后仍以主回调优先，仅在主回调超过 3 秒静默时接管。
     */
    static boolean shouldProcessAuxResults(boolean officialConnected, boolean gattConnected,
                                           boolean primaryScanning, long lastPrimaryCallbackAtMs,
                                           long nowMonoMs, long activeCallbackGraceMs) {
        if (!officialConnected && !gattConnected) {
            return true;
        }
        if (!primaryScanning || lastPrimaryCallbackAtMs <= 0L || nowMonoMs < lastPrimaryCallbackAtMs) {
            return true;
        }
        return (nowMonoMs - lastPrimaryCallbackAtMs) > Math.max(500L, activeCallbackGraceMs);
    }

    /**
     * 判断系统代扫是否需要同步/重建：
     * 1) 未运行、过滤计划变化或功耗模式（BALANCED <-> LOW_LATENCY）不一致；
     * 2) 离车未连接且连续运行满 25 分钟无近期回调（避免系统 30 分钟长扫描降级或长期悬挂失效）；
     * 3) 亮屏硬恢复时若系统代扫已启动满 10 分钟且近期无回调。
     */
    static boolean shouldRefreshAuxScan(boolean systemScanActive, String activeAuxPlanKey,
                                        String desiredPlanKey, int activeAuxMode, int desiredMode,
                                        boolean connected, boolean interactiveRefresh,
                                        long nowMonoMs, long lastAuxStartAtMs,
                                        long lastAuxCallbackAtMs) {
        if (!systemScanActive) return true;
        String activeKey = activeAuxPlanKey == null ? "" : activeAuxPlanKey;
        String desiredKey = desiredPlanKey == null ? "" : desiredPlanKey;
        if (!desiredKey.equals(activeKey) || desiredMode != activeAuxMode) {
            return true;
        }
        if (connected || lastAuxStartAtMs <= 0L || nowMonoMs < lastAuxStartAtMs) {
            return false;
        }
        long auxUptimeMs = nowMonoMs - lastAuxStartAtMs;
        long auxCallbackAgeMs = lastAuxCallbackAtMs <= 0L || nowMonoMs < lastAuxCallbackAtMs
                ? Long.MAX_VALUE : (nowMonoMs - lastAuxCallbackAtMs);
        if (auxUptimeMs >= MAX_STALE_AUX_SCAN_MS && auxCallbackAgeMs >= 60_000L) {
            return true;
        }
        return interactiveRefresh && auxUptimeMs >= INTERACTIVE_AUX_REFRESH_AGE_MS
                && auxCallbackAgeMs >= 15_000L;
    }
}
