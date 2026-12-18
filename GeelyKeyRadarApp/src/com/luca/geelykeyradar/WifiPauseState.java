package com.luca.geelykeyradar;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Wi-Fi 驻留省电状态机（纯 Java）。
 *
 * 将原本散落在 PassiveKeyService 中的“已连接指定 Wi-Fi”与“附近存在指定 Wi-Fi”两条通道
 * 的配置、采样节流、丢失宽限期、亮屏 20 秒全速恢复窗口与聚合暂停判定收拢到同一状态对象。
 */
final class WifiPauseState {

    /** 亮屏/解锁后临时切全速的窗口；之后自动回到低频过滤扫描。 */
    static final long INTERACTIVE_SCAN_MS = 20_000L;

    enum ScanMode {
        LOW_LATENCY,
        BALANCED,
        LOW_POWER
    }

    static final class EvalResult {
        final boolean paused;
        final boolean changed;
        final boolean byConnected;
        final boolean byNearby;

        /** 构造单次 Wi-Fi 暂停判定结果，包含是否发生状态边沿切换。 */
        EvalResult(boolean paused, boolean changed, boolean byConnected, boolean byNearby) {
            this.paused = paused;
            this.changed = changed;
            this.byConnected = byConnected;
            this.byNearby = byNearby;
        }
    }

    private boolean pauseEnabled = false;
    private List<String> pauseSsids = new ArrayList<>();
    private String currentWifiSsid = "";
    private long matchedSinceMs = 0L;
    private boolean sampleDirty = true;
    private long lastSampleAtMs = 0L;
    private long ssidMissingSinceMs = 0L;
    private WifiSsidStatus lastSsidStatus = WifiSsidStatus.OK;

    private boolean nearbyEnabled = false;
    private List<String> nearbySsids = new ArrayList<>();
    private List<String> nearbyBssids = new ArrayList<>();
    private boolean nearbyHit = false;
    private long nearbyHitSinceMs = 0L;
    private long nearbyLastSeenMs = 0L;
    private long lastNearbySampleAtMs = 0L;
    private int nearbyRssi = -127;
    private boolean nearbyReadable = true;

    private boolean paused = false;
    private boolean pausedByConnected = false;
    private boolean pausedByNearby = false;
    private String pauseStatus = "NONE";
    private long interactiveUntilMs = 0L;

    /** 从持久化配置加载双通道开关与名单。 */
    void configure(boolean pauseEnabled, Collection<String> pauseSsids,
                   boolean nearbyEnabled, Collection<String> nearbySsids,
                   Collection<String> nearbyBssids) {
        this.pauseEnabled = pauseEnabled;
        this.pauseSsids = WifiPausePolicy.sanitizeSsidList(pauseSsids);
        this.nearbyEnabled = nearbyEnabled;
        this.nearbySsids = WifiPausePolicy.sanitizeSsidList(nearbySsids);
        this.nearbyBssids = new ArrayList<>(WifiNearbyPresence.sanitizeBssids(nearbyBssids));
    }

    /** 设置已连接 Wi-Fi 省电总开关。 */
    void setPauseEnabled(boolean enabled) {
        pauseEnabled = enabled;
        sampleDirty = true;
        if (!enabled) {
            matchedSinceMs = 0L;
        }
    }

    /** 更新已连接 Wi-Fi 名单并重置稳定期。 */
    List<String> setPauseSsids(Collection<String> ssids) {
        pauseSsids = WifiPausePolicy.sanitizeSsidList(ssids);
        sampleDirty = true;
        matchedSinceMs = 0L;
        return new ArrayList<>(pauseSsids);
    }

    /** 设置附近 Wi-Fi 省电总开关。 */
    void setNearbyEnabled(boolean enabled) {
        nearbyEnabled = enabled;
        lastNearbySampleAtMs = 0L;
        if (!enabled) {
            nearbyHit = false;
            nearbyHitSinceMs = 0L;
            nearbyLastSeenMs = 0L;
            nearbyRssi = -127;
        }
    }

    /** 更新附近 Wi-Fi SSID 名单并重置连续命中计数。 */
    List<String> setNearbySsids(Collection<String> ssids) {
        nearbySsids = WifiPausePolicy.sanitizeSsidList(ssids);
        lastNearbySampleAtMs = 0L;
        nearbyHit = false;
        nearbyHitSinceMs = 0L;
        return new ArrayList<>(nearbySsids);
    }

    /** 更新附近 Wi-Fi BSSID 白名单并重置连续命中计数。 */
    List<String> setNearbyBssids(Collection<String> bssids) {
        Set<String> sanitized = new LinkedHashSet<>(WifiNearbyPresence.sanitizeBssids(bssids));
        nearbyBssids = new ArrayList<>(sanitized);
        lastNearbySampleAtMs = 0L;
        nearbyHit = false;
        nearbyHitSinceMs = 0L;
        return new ArrayList<>(nearbyBssids);
    }

    /** 标记连接态网络发生变化，下轮刷新立即重读 SSID。 */
    void markConnectedSampleDirty() {
        sampleDirty = true;
    }

    /** 判断本轮是否需要对已连接 Wi-Fi 采样。 */
    boolean isConnectedSampleDue(long nowMs) {
        return pauseEnabled && (sampleDirty || lastSampleAtMs == 0L
                || nowMs < lastSampleAtMs
                || (nowMs - lastSampleAtMs) >= WifiPausePolicy.SSID_SAMPLE_INTERVAL_MS);
    }

    /** 处理一次已连接 Wi-Fi SSID 读取结果，维护稳定计时与读取失败宽限。 */
    void onConnectedSsidRead(WifiSsidStatus status, String rawSsid, long nowMs) {
        sampleDirty = false;
        lastSampleAtMs = nowMs;
        lastSsidStatus = status == null ? WifiSsidStatus.ERROR : status;
        if (lastSsidStatus == WifiSsidStatus.OK) {
            ssidMissingSinceMs = 0L;
            currentWifiSsid = rawSsid == null ? "" : rawSsid;
            if (!WifiPausePolicy.matches(pauseSsids, currentWifiSsid)) {
                matchedSinceMs = 0L;
            } else if (matchedSinceMs <= 0L) {
                matchedSinceMs = nowMs;
            }
            return;
        }
        if (ssidMissingSinceMs <= 0L || nowMs < ssidMissingSinceMs) {
            ssidMissingSinceMs = nowMs;
        }
        if (WifiPausePolicy.shouldDropMatchOnFailure(lastSsidStatus, ssidMissingSinceMs, nowMs)) {
            matchedSinceMs = 0L;
            currentWifiSsid = "";
            ssidMissingSinceMs = 0L;
        }
    }

    /** 判断本轮是否需要读取系统附近 Wi-Fi 缓存。 */
    boolean isNearbySampleDue(long nowMs, boolean serviceEnabled) {
        if (!nearbyEnabled || !serviceEnabled) {
            nearbyHit = false;
            nearbyHitSinceMs = 0L;
            nearbyLastSeenMs = 0L;
            nearbyRssi = -127;
            return false;
        }
        return WifiNearbyPresence.isSampleDue(lastNearbySampleAtMs, nowMs);
    }

    /** 处理一次附近 Wi-Fi 扫描结果，返回匹配详情供诊断日志记录。 */
    WifiNearbyPresence.Match onNearbyScanResult(boolean readable,
                                              Collection<WifiNearbyPresence.Observation> observations,
                                              long nowMs) {
        lastNearbySampleAtMs = nowMs;
        nearbyReadable = readable;
        if (!readable) {
            return WifiNearbyPresence.Match.none();
        }
        WifiNearbyPresence.Match match =
                WifiNearbyPresence.find(observations, nearbySsids, nearbyBssids);
        if (match.matched) {
            nearbyRssi = match.strongestRssi;
            nearbyLastSeenMs = nowMs;
            if (!nearbyHit) {
                nearbyHit = true;
                nearbyHitSinceMs = nowMs;
            }
        } else if (nearbyHit) {
            nearbyHit = false;
            nearbyHitSinceMs = 0L;
        }
        return match;
    }

    /** 综合双通道与车辆活动门限，计算当前是否暂停连续全速扫描。 */
    EvalResult evaluate(boolean serviceRunning, boolean serviceEnabled, boolean blockedByTask,
                        boolean officialConnected, boolean gattConnected,
                        boolean pendingControl, boolean wakeActive,
                        long lastVehicleActivityAtMs, long nowMs) {
        if ((!pauseEnabled && !nearbyEnabled) || !serviceEnabled || !serviceRunning) {
            boolean changed = paused;
            paused = false;
            pausedByConnected = false;
            pausedByNearby = false;
            pauseStatus = "NONE";
            matchedSinceMs = 0L;
            currentWifiSsid = "";
            return new EvalResult(false, changed, false, false);
        }
        boolean vehicleBusy = officialConnected || gattConnected || pendingControl || wakeActive;
        boolean pauseByConnected = !blockedByTask && WifiPausePolicy.shouldPauseScan(
                pauseEnabled, serviceEnabled, pauseSsids, currentWifiSsid,
                officialConnected, gattConnected, pendingControl, wakeActive,
                lastVehicleActivityAtMs, matchedSinceMs, nowMs);
        boolean vehicleQuiet = WifiPausePolicy.isVehicleQuietEnough(lastVehicleActivityAtMs, nowMs);
        boolean pauseByNearby = !blockedByTask && !vehicleBusy && vehicleQuiet
                && WifiNearbyPresence.shouldPauseScan(nearbyEnabled, serviceEnabled,
                nearbyHit, nearbyHitSinceMs, nearbyLastSeenMs, nowMs);

        pausedByConnected = pauseByConnected;
        pausedByNearby = pauseByNearby && !pauseByConnected;
        boolean nextPaused = pauseByConnected || pauseByNearby;
        pauseStatus = WifiPausePolicy.pauseStatus(
                nextPaused, pauseByConnected, ssidMissingSinceMs > 0L,
                lastSsidStatus == WifiSsidStatus.NOT_CONNECTED
                        || lastSsidStatus == WifiSsidStatus.NO_WIFI_SERVICE,
                pauseByNearby, nearbyHit, nearbyReadable);
        boolean changed = nextPaused != paused;
        paused = nextPaused;
        return new EvalResult(paused, changed, pausedByConnected, pausedByNearby);
    }

    /** 用户刚亮屏或解锁时，暂停态临时切回 20 秒全速扫描以便快速接近解锁。 */
    void markInteractiveResume(long nowMs) {
        if (paused) {
            interactiveUntilMs = nowMs + INTERACTIVE_SCAN_MS;
        }
    }

    /** 服务关闭时清空当前暂停运行态（保留用户配置）。 */
    void clearRuntimeOnDisable() {
        paused = false;
        pausedByConnected = false;
        pausedByNearby = false;
        pauseStatus = "NONE";
        matchedSinceMs = 0L;
        interactiveUntilMs = 0L;
    }

    /**
     * Wi-Fi 驻留时的低频扫描档位。
     *
     * 已连接通道：车辆很可能就停在家里/公司，用 BALANCED 把发现延迟压到约 2 秒；
     * 附近通道：车辆通常不在此处，用更省电的 LOW_POWER（约 5 秒周期）。
     * 两者发现本车后都会由暂停退出逻辑切回正常全速；亮屏/解锁 20 秒内临时切 LOW_LATENCY。
     */
    ScanMode desiredScanMode(long nowMs) {
        if (nowMs < interactiveUntilMs) {
            return ScanMode.LOW_LATENCY;
        }
        return pausedByNearby ? ScanMode.LOW_POWER : ScanMode.BALANCED;
    }

    /** 是否已打开已连接通道开关。 */
    boolean isPauseEnabled() {
        return pauseEnabled;
    }

    /** 是否已打开附近通道开关。 */
    boolean isNearbyEnabled() {
        return nearbyEnabled;
    }

    /** 当前是否处于 Wi-Fi 省电低频扫描状态。 */
    boolean isPaused() {
        return paused;
    }

    /** 当前暂停是否由“已连接指定 Wi-Fi”通道触发。 */
    boolean isPausedByConnected() {
        return pausedByConnected;
    }

    /** 当前暂停是否由“附近存在指定 Wi-Fi”通道触发。 */
    boolean isPausedByNearby() {
        return pausedByNearby;
    }

    /** 返回当前细分暂停状态码。 */
    String pauseStatus() {
        return pauseStatus;
    }

    /** 返回最近读取到的当前 Wi-Fi SSID。 */
    String currentWifiSsid() {
        return currentWifiSsid;
    }

    /** 返回已配置的连接名单副本。 */
    List<String> pauseSsids() {
        return new ArrayList<>(pauseSsids);
    }

    /** 返回已配置的附近 SSID 名单副本。 */
    List<String> nearbySsids() {
        return new ArrayList<>(nearbySsids);
    }

    /** 返回已配置的附近 BSSID 名单副本。 */
    List<String> nearbyBssids() {
        return new ArrayList<>(nearbyBssids);
    }

    /** 返回最近 SSID 读取失败的起点时间戳（未失败为 0）。 */
    long ssidMissingSinceMs() {
        return ssidMissingSinceMs;
    }

    /** 返回最近一次 SSID 读取结果分类。 */
    WifiSsidStatus lastSsidStatus() {
        return lastSsidStatus;
    }

    /** 返回附近 Wi-Fi 最近一次是否命中。 */
    boolean nearbyHit() {
        return nearbyHit;
    }

    /** 返回附近命中的最强信号强度。 */
    int nearbyRssi() {
        return nearbyRssi;
    }

    /** 返回附近 Wi-Fi 最近一次命中时刻。 */
    long nearbyLastSeenMs() {
        return nearbyLastSeenMs;
    }

    /** 生成脱敏后的常驻通知栏省电文案，不暴露用户 Wi-Fi 名称。 */
    String notificationSummary() {
        if (pausedByConnected) {
            if ("CONNECTED_DISCONNECTED".equals(pauseStatus)) {
                return "Wi-Fi 已断开 · 即将恢复全速扫描";
            }
            if ("CONNECTED_UNREADABLE".equals(pauseStatus)) {
                return "Wi-Fi 名称暂不可读 · 保持低频扫描";
            }
            return "Wi-Fi 驻留省电 · 低频扫描中 · 靠近自动全速";
        }
        if (pausedByNearby) {
            if ("NEARBY_LOST".equals(pauseStatus)) {
                return "附近 Wi-Fi 信号已消失 · 即将恢复全速扫描";
            }
            if ("NEARBY_UNREADABLE".equals(pauseStatus)) {
                return "附近 Wi-Fi 状态暂不可读 · 保持低频扫描";
            }
            return "附近有指定 Wi-Fi · 低频扫描中 · 靠近自动全速";
        }
        return "低频扫描中 · 等待车辆信号";
    }
}
