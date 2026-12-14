package com.luca.geelykeyradar;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Wi-Fi 驻留暂停扫描策略（纯 Java）。
 *
 * 用户可指定多个 Wi-Fi：连接并稳定驻留后暂停 BLE 主扫描与系统代扫，
 * 仅保留周期性极短探测；离开 Wi-Fi、官方钥匙连接、待发车控或探测到本车时立即恢复。
 * 定位与权限读取在 {@link WifiSsidReader}，本类不依赖 Android，便于单测。
 */
final class WifiPausePolicy {

    /** 连接指定 Wi-Fi 后先观察 20 秒，避免路过热点/瞬断就停扫。 */
    static final long WIFI_STABLE_BEFORE_PAUSE_MS = 20_000L;
    /** 距最近一次本车广播/GATT 信号至少 90 秒才允许暂停，防止在车旁停扫。 */
    static final long VEHICLE_QUIET_BEFORE_PAUSE_MS = 90_000L;
    /** 每次安全探测只开 2.5 秒扫描，成本约为持续扫描的 8%。 */
    static final long PROBE_DURATION_MS = 2_500L;
    /** 亮屏时用户更可能走向车辆，缩短探测间隔。 */
    static final long PROBE_INTERVAL_SCREEN_ON_MS = 15_000L;
    /** 息屏时保持 30 秒一次的短探测，兼顾省电与走近车辆的可发现性。 */
    static final long PROBE_INTERVAL_SCREEN_OFF_MS = 30_000L;
    /**
     * 「附近有指定 Wi-Fi」通道的探测间隔。
     *
     * 该通道判定的是「人在公司/家里，车不可能在附近」，误判代价是短暂漏检，
     * 因此探测可以明显放慢，进一步省电；一旦官方连接、GATT、待发车控出现会立即恢复全速。
     */
    static final long NEARBY_PROBE_INTERVAL_SCREEN_ON_MS = 60_000L;
    static final long NEARBY_PROBE_INTERVAL_SCREEN_OFF_MS = 120_000L;
    /** 当前 Wi-Fi 名称最多每 10 秒重读一次；网络回调会立即触发刷新。 */
    static final long SSID_SAMPLE_INTERVAL_MS = 10_000L;
    /** 系统临时隐藏名称（脱敏/定位抖动/权限异常）时，最多再保留暂停 2 分钟。 */
    static final long SSID_TRANSIENT_HOLD_MS = 120_000L;
    /** 明确读到“未连接 Wi-Fi”后仍保留暂停 20 秒，避免重连握手抖动就恢复全速扫描。 */
    static final long SSID_DISCONNECTED_GRACE_MS = 20_000L;
    /** 暂停期间仍需及时结束探测窗口并响应 Wi-Fi 变化，2 秒 tick 足够省电。 */
    static final long PAUSED_TICK_INTERVAL_MS = 2_000L;

    private WifiPausePolicy() {
    }

    /** 规范化 SSID：去掉系统返回的引号与空白；未知/空值返回空串。 */
    static String normalizeSsid(String raw) {
        if (raw == null) return "";
        String value = raw.trim();
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            value = value.substring(1, value.length() - 1).trim();
        }
        if (value.isEmpty()
                || "<unknown ssid>".equalsIgnoreCase(value)
                || "unknown".equalsIgnoreCase(value)
                || "0x".equalsIgnoreCase(value)) {
            return "";
        }
        return value;
    }

    /** 去除空值与重复项，保持用户添加顺序。 */
    static List<String> sanitizeSsidList(Collection<String> raw) {
        Set<String> unique = new LinkedHashSet<>();
        if (raw != null) {
            for (String item : raw) {
                String normalized = normalizeSsid(item);
                if (!normalized.isEmpty()) unique.add(normalized);
            }
        }
        return new ArrayList<>(unique);
    }

    /** 当前 Wi-Fi 是否命中用户名单（SSID 区分大小写，但忽略系统引号差异）。 */
    static boolean matches(Collection<String> configured, String currentSsid) {
        String current = normalizeSsid(currentSsid);
        if (current.isEmpty() || configured == null || configured.isEmpty()) return false;
        for (String candidate : configured) {
            if (current.equals(normalizeSsid(candidate))) return true;
        }
        return false;
    }

    /**
     * 是否应暂停 BLE 扫描。
     *
     * 只有“指定 Wi-Fi 已稳定连接且没有任何车辆活动”时才暂停；官方连接、GATT 连接、
     * 待发车控、正在唤醒官方端、近期本车广播都会立即阻止或退出暂停。
     */
    static boolean shouldPauseScan(boolean wifiPauseEnabled, boolean serviceEnabled,
                                   Collection<String> configuredSsids, String currentSsid,
                                   boolean officialConnected, boolean gattConnected,
                                   boolean pendingControl, boolean wakeActive,
                                   long lastVehicleActivityAtMs, long matchingSsidSinceMs,
                                   long nowMs) {
        if (!wifiPauseEnabled || !serviceEnabled) return false;
        if (officialConnected || gattConnected || pendingControl || wakeActive) return false;
        if (!matches(configuredSsids, currentSsid)) return false;
        if (matchingSsidSinceMs <= 0L || nowMs < matchingSsidSinceMs
                || nowMs - matchingSsidSinceMs < WIFI_STABLE_BEFORE_PAUSE_MS) {
            return false;
        }
        if (lastVehicleActivityAtMs <= 0L) return true;
        return nowMs >= lastVehicleActivityAtMs
                && nowMs - lastVehicleActivityAtMs >= VEHICLE_QUIET_BEFORE_PAUSE_MS;
    }

    /**
     * 读取失败是否属于“系统临时隐藏名称”。
     *
     * Android 在息屏、后台受限、定位抖动时会偶发返回 {@code <unknown ssid>}、缺定位或
     * SecurityException；这类失败不代表用户离开了该 Wi-Fi，不能据此判定退出暂停。
     * 只有“未连接 Wi-Fi”和“没有 Wi-Fi 服务”是明确的离开信号。
     */
    static boolean isTransientSsidFailure(WifiSsidStatus status) {
        if (status == null) return true;
        return status != WifiSsidStatus.NOT_CONNECTED
                && status != WifiSsidStatus.NO_WIFI_SERVICE;
    }

    /**
     * 连续读取失败后是否应放弃已建立的名单匹配。
     *
     * 单次失败只记录起点并继续暂停；超过宽限期才认为真的离开该网络并恢复全速扫描，
     * 避免“暂停 → 恢复 → 再暂停”反复抖动。
     */
    static boolean shouldDropMatchOnFailure(WifiSsidStatus status, long missingSinceMs, long nowMs) {
        if (missingSinceMs <= 0L || nowMs < missingSinceMs) return false;
        long grace = isTransientSsidFailure(status)
                ? SSID_TRANSIENT_HOLD_MS : SSID_DISCONNECTED_GRACE_MS;
        return nowMs - missingSinceMs >= grace;
    }

    /**
     * 距最近一次本车信号是否已足够久。
     *
     * 两条暂停通道共用：达成后才允许停扫，保证「刚看到本车」时绝不进入暂停，
     * 避免同名 AP 误判把真正的靠近解锁挡掉。从未见过本车（&lt;=0）视为满足。
     */
    static boolean isVehicleQuietEnough(long lastVehicleActivityAtMs, long nowMs) {
        if (lastVehicleActivityAtMs <= 0L) return true;
        return nowMs >= lastVehicleActivityAtMs
                && nowMs - lastVehicleActivityAtMs >= VEHICLE_QUIET_BEFORE_PAUSE_MS;
    }

    static long probeIntervalMs(boolean screenOn) {
        return screenOn ? PROBE_INTERVAL_SCREEN_ON_MS : PROBE_INTERVAL_SCREEN_OFF_MS;
    }

    /** 暂停原因不同，探测节奏不同：附近判定允许更慢，连上已知网络保持原节奏。 */
    static long probeIntervalMs(boolean screenOn, boolean byNearby) {
        if (!byNearby) return probeIntervalMs(screenOn);
        return screenOn ? NEARBY_PROBE_INTERVAL_SCREEN_ON_MS : NEARBY_PROBE_INTERVAL_SCREEN_OFF_MS;
    }

    static boolean shouldProbe(boolean paused, long lastProbeAtMs, long nowMs,
                               boolean screenOn, boolean forceProbe, boolean byNearby) {
        if (!paused) return false;
        if (forceProbe) return true;
        if (lastProbeAtMs <= 0L) return true;
        if (nowMs < lastProbeAtMs) return true;
        return nowMs - lastProbeAtMs >= probeIntervalMs(screenOn, byNearby);
    }

    /** 暂停期间是否该发起一次短探测；亮屏/解锁可强制提前一次。 */
    static boolean shouldProbe(boolean paused, long lastProbeAtMs, long nowMs,
                               boolean screenOn, boolean forceProbe) {
        if (!paused) return false;
        if (forceProbe) return true;
        if (lastProbeAtMs <= 0L) return true;
        if (nowMs < lastProbeAtMs) return true;
        return nowMs - lastProbeAtMs >= probeIntervalMs(screenOn);
    }
}
