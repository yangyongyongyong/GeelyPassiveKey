package com.luca.geelykeyradar;

import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Handler;
import android.os.SystemClock;

import java.util.Collection;
import java.util.List;

/**
 * Wi-Fi 驻留省电 Android 控制器。
 *
 * 封装系统网络回调注册/防抖、SSID 与周边 Wi-Fi 扫描缓存读取、配置持久化以及诊断日志，
 * 状态转移与暂停判定全部委托给纯 Java 状态机 {@link WifiPauseState}。
 */
final class WifiPauseController {

    interface Host {
        boolean isServiceRunning();

        boolean isServiceEnabled();

        boolean isScanning();

        boolean isBlockedByTask();

        boolean isOfficialConnected();

        boolean isGattConnected();

        boolean hasPendingDispatch();

        boolean isWakeActive();

        long lastVehicleActivityAtMs();

        boolean isScreenOn();

        void onStartScanNeeded(boolean cancelPendingRestart);

        void onStopScanNeeded();

        void onResyncScanPowerMode(long nowMs, boolean urgentUpgrade);

        void onAppendLog(String message);

        void onUpdateNotification(boolean force);
    }

    private final Context context;
    private final Handler handler;
    private final Host host;
    private final WifiPauseState state = new WifiPauseState();
    private VehicleIdentityStore identityStore;
    private WifiNearbyScanner.Status lastNearbyScannerStatus = WifiNearbyScanner.Status.EMPTY;
    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback wifiNetworkCallback;

    private final Runnable wifiReevaluateRunnable = new Runnable() {
        /** 合并短时间内的多次网络回调，重新判定是否进入或退出 Wi-Fi 省电。 */
        @Override
        public void run() {
            if (!host.isServiceRunning() || !host.isServiceEnabled()) return;
            long now = SystemClock.elapsedRealtime();
            boolean wasPaused = state.isPaused();
            state.markConnectedSampleDirty();
            boolean paused = refresh(now);
            if (paused && !wasPaused) {
                if (host.isScanning()) host.onStopScanNeeded();
            } else if (!paused && wasPaused && !host.isScanning()) {
                host.onStartScanNeeded(false);
            }
            DiagnosticLog.detail("Power", "WIFI_RECHECK", "paused=" + paused
                    + " status=" + state.pauseStatus()
                    + " ssid_id=" + DiagnosticLog.fingerprint(state.currentWifiSsid())
                    + " ssid_status=" + state.lastSsidStatus()
                    + " missing_ms=" + age(now, state.ssidMissingSinceMs())
                    + " scanning=" + host.isScanning());
            host.onUpdateNotification(true);
        }
    };

    /** 构造 Wi-Fi 省电控制器，绑定应用上下文、主线程 Handler 与主服务宿主回调。 */
    WifiPauseController(Context context, Handler handler, Host host) {
        this.context = context.getApplicationContext();
        this.handler = handler;
        this.host = host;
    }

    /** 从 VehicleIdentityStore 初始化双通道开关和名单。 */
    void loadFromStore(VehicleIdentityStore store) {
        this.identityStore = store;
        state.configure(
                store.isWifiPauseEnabled(),
                store.getWifiPauseSsids(),
                store.isWifiNearbyPauseEnabled(),
                store.getWifiNearbySsids(),
                store.getWifiNearbyBssids());
    }

    /** 注册 Wi-Fi 网络可用/丢失监听，确保断网时立即恢复扫描。 */
    void registerNetworkCallback() {
        try {
            if (wifiNetworkCallback != null) return;
            connectivityManager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (connectivityManager == null) return;
            wifiNetworkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    onWifiNetworkChanged();
                }

                @Override
                public void onLost(Network network) {
                    onWifiNetworkChanged();
                }
            };
            NetworkRequest request = new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .build();
            connectivityManager.registerNetworkCallback(request, wifiNetworkCallback);
        } catch (Throwable error) {
            wifiNetworkCallback = null;
            DiagnosticLog.bridgeError("Power", "WIFI_CALLBACK_ERROR", error);
        }
    }

    /** 注销网络监听并移除在途重算回调。 */
    void unregisterNetworkCallback() {
        handler.removeCallbacks(wifiReevaluateRunnable);
        if (wifiNetworkCallback == null || connectivityManager == null) return;
        try {
            connectivityManager.unregisterNetworkCallback(wifiNetworkCallback);
        } catch (Throwable ignored) {
        }
        wifiNetworkCallback = null;
    }

    /** 防抖合并系统网络变更回调，延迟 300ms 触发重算。 */
    private void onWifiNetworkChanged() {
        handler.removeCallbacks(wifiReevaluateRunnable);
        handler.postDelayed(wifiReevaluateRunnable, 300L);
    }

    /** 开关「已连接指定 Wi-Fi 省电」。 */
    void setWifiPauseEnabled(boolean enabled) {
        state.setPauseEnabled(enabled);
        if (identityStore != null) identityStore.setWifiPauseEnabled(enabled);
        long now = SystemClock.elapsedRealtime();
        boolean paused = refresh(now);
        resyncScanAfterConfigChange(now);
        List<String> ssids = state.pauseSsids();
        DiagnosticLog.event("Power", "WIFI_PAUSE_SET",
                "enabled=" + enabled + " paused=" + paused + " list=" + ssids.size());
        host.onAppendLog("Wi-Fi 驻留省电: " + (enabled
                ? "开（连接指定 Wi-Fi 时低频扫描，息屏靠近仍可解锁）"
                : "关（保持正常扫描）"));
        host.onUpdateNotification(true);
    }

    /** 更新已连接 Wi-Fi 名单。 */
    void setWifiPauseSsids(Collection<String> ssids) {
        List<String> cleaned = state.setPauseSsids(ssids);
        if (identityStore != null) identityStore.setWifiPauseSsids(cleaned);
        long now = SystemClock.elapsedRealtime();
        boolean paused = refresh(now);
        resyncScanAfterConfigChange(now);
        DiagnosticLog.event("Power", "WIFI_PAUSE_LIST_SET",
                "count=" + cleaned.size() + " paused=" + paused);
        host.onAppendLog("Wi-Fi 省电名单已更新: " + cleaned.size() + " 个网络");
        host.onUpdateNotification(true);
    }

    /** 开关「附近存在指定 Wi-Fi 时暂停扫描」。 */
    void setWifiNearbyEnabled(boolean enabled) {
        state.setNearbyEnabled(enabled);
        if (identityStore != null) identityStore.setWifiNearbyPauseEnabled(enabled);
        long now = SystemClock.elapsedRealtime();
        boolean paused = refresh(now);
        if (paused && host.isScanning()) {
            host.onStopScanNeeded();
        } else if (!paused && host.isServiceEnabled() && !host.isScanning()) {
            host.onStartScanNeeded(true);
        }
        DiagnosticLog.event("Power", "WIFI_NEARBY_SET", "enabled=" + enabled
                + " paused=" + paused + " list=" + state.nearbySsids().size());
        host.onAppendLog("附近 Wi-Fi 省电: " + (enabled
                ? "开（检测到名单内 Wi-Fi 时暂停扫描，不必连接）"
                : "关（不再按周边网络暂停）"));
        host.onUpdateNotification(true);
    }

    /** 更新附近 Wi-Fi SSID 名单。 */
    void setWifiNearbySsids(Collection<String> ssids) {
        List<String> cleaned = state.setNearbySsids(ssids);
        if (identityStore != null) identityStore.setWifiNearbySsids(cleaned);
        long now = SystemClock.elapsedRealtime();
        boolean paused = refresh(now);
        if (!paused && host.isServiceEnabled() && !host.isScanning()) {
            host.onStartScanNeeded(true);
        }
        DiagnosticLog.event("Power", "WIFI_NEARBY_LIST_SET", "count=" + cleaned.size()
                + " bssid=" + state.nearbyBssids().size()
                + " paused=" + paused);
        host.onAppendLog("附近 Wi-Fi 名单已更新: " + cleaned.size() + " 个网络");
        host.onUpdateNotification(true);
    }

    /** 更新可选 BSSID 白名单，用于排除隔壁同名 AP。 */
    void setWifiNearbyBssids(Collection<String> bssids) {
        List<String> cleaned = state.setNearbyBssids(bssids);
        if (identityStore != null) identityStore.setWifiNearbyBssids(cleaned);
        long now = SystemClock.elapsedRealtime();
        refresh(now);
        DiagnosticLog.event("Power", "WIFI_NEARBY_BSSID_SET", "count=" + cleaned.size());
        host.onUpdateNotification(true);
    }

    /** 配置变更后按需启动扫描或切换功耗档位。 */
    private void resyncScanAfterConfigChange(long now) {
        if (!host.isServiceEnabled()) return;
        if (!host.isScanning()) {
            host.onStartScanNeeded(true);
        } else {
            host.onResyncScanPowerMode(now, true);
        }
    }

    /** 采样当前 Wi-Fi 与周边缓存，并按车辆活动门限刷新暂停状态。 */
    boolean refresh(long now) {
        boolean serviceEnabled = host.isServiceEnabled();
        boolean running = host.isServiceRunning();
        if ((state.isPauseEnabled() || state.isNearbyEnabled()) && serviceEnabled && running) {
            if (state.isConnectedSampleDue(now)) {
                WifiSsidReader.Result result = WifiSsidReader.read(context);
                state.onConnectedSsidRead(result.status, result.ssid, now);
            }
            if (state.isNearbySampleDue(now, serviceEnabled)) {
                WifiNearbyScanner.Result nearbyResult = WifiNearbyScanner.read(context);
                lastNearbyScannerStatus = nearbyResult.status;
                boolean readable = nearbyResult.status == WifiNearbyScanner.Status.OK
                        || nearbyResult.status == WifiNearbyScanner.Status.EMPTY;
                WifiNearbyPresence.Match match = state.onNearbyScanResult(
                        readable, nearbyResult.observations, now);
                if (!readable) {
                    DiagnosticLog.detail("Power", "WIFI_NEARBY_SAMPLE", "status=" + nearbyResult.status
                            + " hit=" + state.nearbyHit() + " list=" + state.nearbySsids().size());
                } else {
                    DiagnosticLog.detail("Power", "WIFI_NEARBY_SAMPLE",
                            "status=" + nearbyResult.status
                                    + " scanned=" + nearbyResult.observations.size()
                                    + " hit=" + match.matched
                                    + " count=" + match.count
                                    + " rssi=" + match.strongestRssi
                                    + " list=" + state.nearbySsids().size()
                                    + " bssid_list=" + state.nearbyBssids().size());
                }
            }
        }
        long lastVehicleActivityAtMs = host.lastVehicleActivityAtMs();
        WifiPauseState.EvalResult eval = state.evaluate(
                running, serviceEnabled, host.isBlockedByTask(),
                host.isOfficialConnected(), host.isGattConnected(),
                host.hasPendingDispatch(), host.isWakeActive(),
                lastVehicleActivityAtMs, now);
        if (eval.changed) {
            DiagnosticLog.event("Power", eval.paused ? "WIFI_PAUSE_ENTER" : "WIFI_PAUSE_EXIT",
                    "by_connected=" + eval.byConnected + " by_nearby=" + eval.byNearby
                            + " ssid_id=" + DiagnosticLog.fingerprint(state.currentWifiSsid())
                            + " ssid_status=" + state.lastSsidStatus()
                            + " missing_ms=" + age(now, state.ssidMissingSinceMs())
                            + " nearby_hit=" + state.nearbyHit()
                            + " nearby_rssi=" + state.nearbyRssi()
                            + " nearby_status=" + lastNearbyScannerStatus
                            + " nearby_seen_ms=" + age(now, state.nearbyLastSeenMs())
                            + " list=" + state.pauseSsids().size()
                            + " vehicle_age_ms=" + age(now, lastVehicleActivityAtMs)
                            + " official=" + host.isOfficialConnected()
                            + " gatt=" + host.isGattConnected()
                            + " screen_on=" + host.isScreenOn()
                            + " scanning=" + host.isScanning());
            if (!eval.paused && serviceEnabled && !host.isScanning()) {
                host.onStartScanNeeded(true);
            }
        }
        return eval.paused;
    }

    /** 将控制器中的 Wi-Fi 省电状态填充到界面只读快照。 */
    void fillStatus(PassiveKeyService.Status status, long now) {
        List<String> pauseList = state.pauseSsids();
        List<String> nearbyList = state.nearbySsids();
        List<String> nearbyBssidList = state.nearbyBssids();
        status.wifiPauseEnabled = state.isPauseEnabled();
        status.wifiPaused = state.isPaused();
        status.wifiPauseStatus = state.pauseStatus();
        status.currentWifiSsid = state.currentWifiSsid();
        status.wifiPauseSsidCount = pauseList.size();
        status.wifiSsidStatus = state.lastSsidStatus() == null ? "" : state.lastSsidStatus().name();
        long missingSince = state.ssidMissingSinceMs();
        status.wifiSsidMissingMs = missingSince <= 0L ? -1L : Math.max(0L, now - missingSince);
        status.wifiNearbyEnabled = state.isNearbyEnabled();
        status.wifiNearbyHit = state.nearbyHit();
        status.wifiNearbyRssi = state.nearbyRssi();
        status.wifiNearbySsidCount = nearbyList.size();
        status.wifiNearbyBssidCount = nearbyBssidList.size();
        status.wifiNearbyStatus = lastNearbyScannerStatus == null ? "" : lastNearbyScannerStatus.name();
        status.wifiPausedByNearby = state.isPausedByNearby();
        status.wifiPausedByConnected = state.isPausedByConnected();
        status.wifiSsidPermission = WifiSsidReader.hasSsidPermission(context);
    }

    /** 把纯 Java 档位映射为 Android ScanSettings 扫描模式常量。 */
    int desiredAndroidScanMode(long now) {
        WifiPauseState.ScanMode mode = state.desiredScanMode(now);
        if (mode == WifiPauseState.ScanMode.LOW_LATENCY) return ScanSettings.SCAN_MODE_LOW_LATENCY;
        if (mode == WifiPauseState.ScanMode.LOW_POWER) return ScanSettings.SCAN_MODE_LOW_POWER;
        return ScanSettings.SCAN_MODE_BALANCED;
    }

    /** 用户亮屏/解锁时触发 20 秒临时全速恢复窗口。 */
    void markInteractiveResume(long now) {
        state.markInteractiveResume(now);
    }

    /** 服务关闭时清空暂停态。 */
    void clearRuntimeOnDisable() {
        state.clearRuntimeOnDisable();
    }

    /** 当前是否处于 Wi-Fi 省电状态。 */
    boolean isPaused() {
        return state.isPaused();
    }

    /** 是否启用已连接 Wi-Fi 省电。 */
    boolean isPauseEnabled() {
        return state.isPauseEnabled();
    }

    /** 是否启用附近 Wi-Fi 省电。 */
    boolean isNearbyEnabled() {
        return state.isNearbyEnabled();
    }

    /** 返回当前 Wi-Fi SSID。 */
    String currentWifiSsid() {
        return state.currentWifiSsid();
    }

    /** 返回已连接 Wi-Fi 名单副本。 */
    List<String> pauseSsids() {
        return state.pauseSsids();
    }

    /** 返回附近 Wi-Fi SSID 名单副本。 */
    List<String> nearbySsids() {
        return state.nearbySsids();
    }

    /** 返回附近 Wi-Fi BSSID 名单副本。 */
    List<String> nearbyBssids() {
        return state.nearbyBssids();
    }

    /** 返回供常驻通知展示的脱敏省电文案。 */
    String notificationSummary() {
        return state.notificationSummary();
    }

    /** 返回环境诊断里的脱敏 Wi-Fi 省电片段。 */
    String environmentDiagnostic() {
        return "wifi_pause=" + state.isPauseEnabled()
                + " wifi_paused=" + state.isPaused()
                + " wifi_ssid_id=" + DiagnosticLog.fingerprint(state.currentWifiSsid());
    }

    /** 计算单调时间间隔，未观测到起点时返回 -1。 */
    private static long age(long now, long observedAt) {
        return observedAt <= 0L || now < observedAt ? -1L : (now - observedAt);
    }
}
