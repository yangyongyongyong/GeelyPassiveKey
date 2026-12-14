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
        pauseStatusReflectsLossImmediately();
        transientSsidFailuresKeepPause();
        chargingDoesNotAffectScanPause();
        vehicleQuietGateBlocksNearbyMisjudgement();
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


    /** 一次 SSID 读失败不能立即退出暂停；持续失败才恢复全速扫描。 */
    private static void transientSsidFailuresKeepPause() {
        long now = 11_000_000L;
        check(WifiPausePolicy.isTransientSsidFailure(WifiSsidStatus.UNKNOWN_SSID),
                "系统脱敏 SSID 属于临时失败");
        check(WifiPausePolicy.isTransientSsidFailure(WifiSsidStatus.LOCATION_DISABLED),
                "定位关闭属于临时失败");
        check(WifiPausePolicy.isTransientSsidFailure(WifiSsidStatus.NO_LOCATION_PERMISSION),
                "缺定位权限属于临时失败");
        check(WifiPausePolicy.isTransientSsidFailure(WifiSsidStatus.SECURITY_EXCEPTION),
                "读取被拒属于临时失败");
        check(!WifiPausePolicy.isTransientSsidFailure(WifiSsidStatus.NOT_CONNECTED),
                "明确未连接 Wi-Fi 不是临时失败");
        check(!WifiPausePolicy.isTransientSsidFailure(WifiSsidStatus.NO_WIFI_SERVICE),
                "无 Wi-Fi 服务不是临时失败");

        check(!WifiPausePolicy.shouldDropMatchOnFailure(
                        WifiSsidStatus.UNKNOWN_SSID, now, now),
                "刚失败一次不能立刻丢弃名单匹配");
        check(!WifiPausePolicy.shouldDropMatchOnFailure(
                        WifiSsidStatus.UNKNOWN_SSID, now - 30_000L, now),
                "临时失败 30 秒内应继续暂停，避免抖动");
        check(WifiPausePolicy.shouldDropMatchOnFailure(
                        WifiSsidStatus.UNKNOWN_SSID,
                        now - WifiPausePolicy.SSID_TRANSIENT_HOLD_MS, now),
                "临时失败超过宽限期应恢复扫描");
        check(WifiPausePolicy.shouldDropMatchOnFailure(
                        WifiSsidStatus.NOT_CONNECTED,
                        now - WifiPausePolicy.SSID_DISCONNECTED_GRACE_MS, now),
                "确认断开 Wi-Fi 后超过短宽限应恢复扫描");
        check(!WifiPausePolicy.shouldDropMatchOnFailure(
                        WifiSsidStatus.NOT_CONNECTED,
                        now - 5_000L, now),
                "重连握手的短抖动不应打断暂停");
    }

    /** 插线禁控只拦车控，不参与扫描暂停判定，两条策略互不干扰。 */
    private static void chargingDoesNotAffectScanPause() {
        long now = 13_000_000L;
        List<String> ssids = Collections.singletonList("Home");
        long matchedSince = now - 60_000L;
        check(WifiPausePolicy.shouldPauseScan(true, true, ssids, "Home",
                        false, false, false, false, 0L, matchedSince, now),
                "插线禁控开启时仍应允许 Wi-Fi 驻留暂停扫描");
        check(WifiPausePolicy.shouldPauseScan(true, true, ssids, "Home",
                        false, false, false, false, now - 500_000L, matchedSince, now),
                "长时间无车辆信号时仍应允许暂停");
    }

    /** 同名 AP 误判不能掩盖「车就在旁边」：近期见过本车时必须拒绝进入暂停。 */
    private static void vehicleQuietGateBlocksNearbyMisjudgement() {
        long now = 15_000_000L;
        check(WifiPausePolicy.isVehicleQuietEnough(0L, now),
                "从未见过本车时应视为安静（公司场景）");
        check(!WifiPausePolicy.isVehicleQuietEnough(now - 5_000L, now),
                "5 秒前刚看到本车，绝不能停扫");
        check(!WifiPausePolicy.isVehicleQuietEnough(
                        now - WifiPausePolicy.VEHICLE_QUIET_BEFORE_PAUSE_MS + 1L, now),
                "未满安静门限不能停扫");
        check(WifiPausePolicy.isVehicleQuietEnough(
                        now - WifiPausePolicy.VEHICLE_QUIET_BEFORE_PAUSE_MS, now),
                "满安静门限后允许停扫");
        // 时间回拨（系统时间/单调时钟异常）时应保守拒绝，而不是错误地停扫。
        check(!WifiPausePolicy.isVehicleQuietEnough(now + 10_000L, now),
                "时间回拨时必须保守拒绝停扫");
    }

    /** Wi-Fi 断开/附近信号消失时，通知状态必须立刻变化，而不是等宽限期结束。 */
    private static void pauseStatusReflectsLossImmediately() {
        check("NONE".equals(WifiPausePolicy.pauseStatus(
                        false, false, false, false, false, false, true)),
                "未暂停时必须返回 NONE");
        check("CONNECTED".equals(WifiPausePolicy.pauseStatus(
                        true, true, false, false, false, false, true)),
                "仍在指定 Wi-Fi 上时显示 CONNECTED");
        check("CONNECTED_DISCONNECTED".equals(WifiPausePolicy.pauseStatus(
                        true, true, true, true, false, false, true)),
                "明确断开 Wi-Fi 时必须立即显示 CONNECTED_DISCONNECTED");
        check("CONNECTED_UNREADABLE".equals(WifiPausePolicy.pauseStatus(
                        true, true, true, false, false, false, true)),
                "临时读不到名称时显示 CONNECTED_UNREADABLE");
        check("NEARBY".equals(WifiPausePolicy.pauseStatus(
                        true, false, false, false, true, true, true)),
                "附近命中且可读时显示 NEARBY");
        check("NEARBY_LOST".equals(WifiPausePolicy.pauseStatus(
                        true, false, false, false, true, false, true)),
                "附近信号消失时必须立即显示 NEARBY_LOST");
        check("NEARBY_UNREADABLE".equals(WifiPausePolicy.pauseStatus(
                        true, false, false, false, true, true, false)),
                "附近采样失败时显示 NEARBY_UNREADABLE");
        check(WifiPausePolicy.PAUSED_TICK_INTERVAL_MS > PowerSavePolicy.NORMAL_TICK_INTERVAL_MS,
                "低频扫描 tick 应慢于正常 tick 以省电");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
