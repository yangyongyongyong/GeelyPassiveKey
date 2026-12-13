package com.luca.geelykeyradar;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Wi-Fi 驻留暂停扫描策略纯 Java 回归测试。 */
public final class WifiPausePolicyTest {
    public static void main(String[] args) {
        normalizesQuotedAndUnknownSsids();
        requiresMatchingStableSsid();
        vehicleActivityBlocksPauseUntilQuiet();
        connectionsAndControlsBlockPause();
        probeCadenceMatchesScreenState();
        System.out.println("WifiPausePolicyTest passed");
    }

    private static void normalizesQuotedAndUnknownSsids() {
        check("HomeWiFi".equals(WifiPausePolicy.normalizeSsid("\"HomeWiFi\"")),
                "系统返回的引号应被去掉");
        check("HomeWiFi".equals(WifiPausePolicy.normalizeSsid("  HomeWiFi  ")),
                "首尾空白应被去掉");
        check(WifiPausePolicy.normalizeSsid("<unknown ssid>").isEmpty(),
                "无定位权限时的未知 SSID 不能当成有效网络");
        check(WifiPausePolicy.normalizeSsid(null).isEmpty(), "null 不能当成有效网络");
        List<String> sanitized = WifiPausePolicy.sanitizeSsidList(
                Arrays.asList("Office", "\"Office\"", "", "<unknown ssid>", "Home"));
        check(sanitized.equals(Arrays.asList("Office", "Home")),
                "名单应去重、去空并保持添加顺序，实际=" + sanitized);
    }

    private static void requiresMatchingStableSsid() {
        long now = 1_000_000L;
        List<String> ssids = Arrays.asList("Home", "Office");
        check(!WifiPausePolicy.shouldPauseScan(true, true, ssids, "Home",
                        false, false, false, false, 0L, 0L, now),
                "刚连上 Wi-Fi 不能立即停扫");
        check(!WifiPausePolicy.shouldPauseScan(true, true, ssids, "Home",
                        false, false, false, false, 0L,
                        now - WifiPausePolicy.WIFI_STABLE_BEFORE_PAUSE_MS + 1L, now),
                "未满稳定观察期不能停扫");
        check(WifiPausePolicy.shouldPauseScan(true, true, ssids, "Home",
                        false, false, false, false, 0L,
                        now - WifiPausePolicy.WIFI_STABLE_BEFORE_PAUSE_MS, now),
                "命中名单且稳定后应暂停扫描");
        check(!WifiPausePolicy.shouldPauseScan(true, true, ssids, "Neighbor",
                        false, false, false, false, 0L,
                        now - WifiPausePolicy.WIFI_STABLE_BEFORE_PAUSE_MS, now),
                "未命中名单的 Wi-Fi 不得停扫");
        check(!WifiPausePolicy.shouldPauseScan(true, true, ssids, "",
                        false, false, false, false, 0L,
                        now - WifiPausePolicy.WIFI_STABLE_BEFORE_PAUSE_MS, now),
                "读不到 SSID 时不得停扫");
        check(!WifiPausePolicy.shouldPauseScan(false, true, ssids, "Home",
                        false, false, false, false, 0L,
                        now - WifiPausePolicy.WIFI_STABLE_BEFORE_PAUSE_MS, now),
                "功能关闭时不得停扫");
        check(!WifiPausePolicy.shouldPauseScan(true, false, ssids, "Home",
                        false, false, false, false, 0L,
                        now - WifiPausePolicy.WIFI_STABLE_BEFORE_PAUSE_MS, now),
                "服务总开关关闭时不得停扫");
        check(!WifiPausePolicy.shouldPauseScan(true, true, Collections.emptyList(), "Home",
                        false, false, false, false, 0L, now - 60_000L, now),
                "空名单不得停扫");
    }

    private static void vehicleActivityBlocksPauseUntilQuiet() {
        long now = 5_000_000L;
        List<String> ssids = Collections.singletonList("Home");
        long matchedSince = now - 60_000L;
        check(!WifiPausePolicy.shouldPauseScan(true, true, ssids, "Home",
                        false, false, false, false,
                        now - WifiPausePolicy.VEHICLE_QUIET_BEFORE_PAUSE_MS + 1L,
                        matchedSince, now),
                "刚看到本车广播/信号时不得停扫");
        check(WifiPausePolicy.shouldPauseScan(true, true, ssids, "Home",
                        false, false, false, false,
                        now - WifiPausePolicy.VEHICLE_QUIET_BEFORE_PAUSE_MS,
                        matchedSince, now),
                "车辆安静超过阈值后可停扫");
    }

    private static void connectionsAndControlsBlockPause() {
        long now = 7_000_000L;
        List<String> ssids = Collections.singletonList("Home");
        long matchedSince = now - 60_000L;
        check(!WifiPausePolicy.shouldPauseScan(true, true, ssids, "Home",
                        true, false, false, false, 0L, matchedSince, now),
                "官方钥匙连接时不得停扫");
        check(!WifiPausePolicy.shouldPauseScan(true, true, ssids, "Home",
                        false, true, false, false, 0L, matchedSince, now),
                "GATT 连接态不得停扫");
        check(!WifiPausePolicy.shouldPauseScan(true, true, ssids, "Home",
                        false, false, true, false, 0L, matchedSince, now),
                "有待发车控时不得停扫");
        check(!WifiPausePolicy.shouldPauseScan(true, true, ssids, "Home",
                        false, false, false, true, 0L, matchedSince, now),
                "正在唤醒官方端时不得停扫");
    }

    private static void probeCadenceMatchesScreenState() {
        long now = 9_000_000L;
        check(WifiPausePolicy.probeIntervalMs(true) == WifiPausePolicy.PROBE_INTERVAL_SCREEN_ON_MS,
                "亮屏探测间隔应更短");
        check(WifiPausePolicy.probeIntervalMs(false) == WifiPausePolicy.PROBE_INTERVAL_SCREEN_OFF_MS,
                "息屏探测间隔应更长");
        check(WifiPausePolicy.shouldProbe(true, 0L, now, false, false),
                "暂停后应尽快探测一次");
        check(!WifiPausePolicy.shouldProbe(true, now - 1_000L, now, false, false),
                "探测间隔未到不应重复开扫描");
        check(WifiPausePolicy.shouldProbe(true, now - 1_000L, now, false, true),
                "亮屏/解锁可强制提前探测");
        check(!WifiPausePolicy.shouldProbe(false, 0L, now, true, true),
                "未暂停时不应走探测路径");
        check(PowerSavePolicy.NORMAL_TICK_INTERVAL_MS < WifiPausePolicy.PAUSED_TICK_INTERVAL_MS,
                "暂停 tick 应慢于正常 tick 以省电");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
