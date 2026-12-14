package com.luca.geelykeyradar;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 「附近存在指定 Wi-Fi」判定策略纯 Java 回归测试。 */
public final class WifiNearbyPresenceTest {
    public static void main(String[] args) {
        matchesBySsidWithinThreshold();
        rejectsWeakAndHiddenNetworks();
        bssidWhitelistIsOptionalButStrict();
        requiresContinuousHitBeforePause();
        keepsPauseDuringLostGrace();
        sampleCadenceIsThrottled();
        outputRoundTrip();
        System.out.println("WifiNearbyPresenceTest passed");
    }

    private static void matchesBySsidWithinThreshold() {
        List<WifiNearbyPresence.Observation> observations = Arrays.asList(
                new WifiNearbyPresence.Observation("Home", "aa:bb:cc:dd:ee:01", -70),
                new WifiNearbyPresence.Observation("CompanyWiFi", "aa:bb:cc:dd:ee:02", -60),
                new WifiNearbyPresence.Observation("Neighbor", "aa:bb:cc:dd:ee:03", -50));
        WifiNearbyPresence.Match match = WifiNearbyPresence.find(observations,
                Collections.singletonList("CompanyWiFi"), Collections.emptyList());
        check(match.matched, "应命中名单内网络");
        check(match.strongestRssi == -60, "应取命中网络的最强信号，实际=" + match.strongestRssi);
        check(match.count == 1, "命中条目数应为 1，实际=" + match.count);

        // 系统返回带引号的 SSID 也应命中。
        WifiNearbyPresence.Match quoted = WifiNearbyPresence.find(
                Collections.singletonList(
                        new WifiNearbyPresence.Observation("\"CompanyWiFi\"", "", -55)),
                Collections.singletonList("CompanyWiFi"), Collections.emptyList());
        check(quoted.matched, "带引号的 SSID 应被规范化后命中");
        check(quoted.strongestRssi == -55, "应保留原始信号强度");
    }

    private static void rejectsWeakAndHiddenNetworks() {
        // 低于门限视为隔壁/远处网络。
        WifiNearbyPresence.Match weak = WifiNearbyPresence.find(
                Collections.singletonList(new WifiNearbyPresence.Observation(
                        "CompanyWiFi", "aa:bb:cc:dd:ee:02",
                        WifiNearbyPresence.NEARBY_MIN_RSSI_DBM - 1)),
                Collections.singletonList("CompanyWiFi"), Collections.emptyList());
        check(!weak.matched, "弱于门限的同名 AP 不应计入命中");

        WifiNearbyPresence.Match atThreshold = WifiNearbyPresence.find(
                Collections.singletonList(new WifiNearbyPresence.Observation(
                        "CompanyWiFi", "aa:bb:cc:dd:ee:02",
                        WifiNearbyPresence.NEARBY_MIN_RSSI_DBM)),
                Collections.singletonList("CompanyWiFi"), Collections.emptyList());
        check(atThreshold.matched, "恰好等于门限应计入命中");

        // 隐藏网络 SSID 为空，无法按名称判定。
        WifiNearbyPresence.Match hidden = WifiNearbyPresence.find(
                Collections.singletonList(new WifiNearbyPresence.Observation("", "aa:bb:cc:dd:ee:02", -50)),
                Collections.singletonList("CompanyWiFi"), Collections.emptyList());
        check(!hidden.matched, "隐藏网络不应命中");

        check(!WifiNearbyPresence.find(Collections.emptyList(),
                        Collections.singletonList("CompanyWiFi"), Collections.emptyList()).matched,
                "空扫描列表不应命中");
        check(!WifiNearbyPresence.find(
                        Collections.singletonList(new WifiNearbyPresence.Observation(
                                "CompanyWiFi", "aa:bb:cc:dd:ee:02", -50)),
                        Collections.emptyList(), Collections.emptyList()).matched,
                "空名单不应命中任何网络");
    }

    private static void bssidWhitelistIsOptionalButStrict() {
        List<WifiNearbyPresence.Observation> observations = Arrays.asList(
                new WifiNearbyPresence.Observation("CompanyWiFi", "AA:BB:CC:DD:EE:02", -55),
                new WifiNearbyPresence.Observation("CompanyWiFi", "aa:bb:cc:dd:ee:99", -50));
        List<String> ssids = Collections.singletonList("CompanyWiFi");

        // 未配置 BSSID：两个同名 AP 都算命中。
        WifiNearbyPresence.Match anyBssid =
                WifiNearbyPresence.find(observations, ssids, Collections.emptyList());
        check(anyBssid.matched && anyBssid.count == 2,
                "未配置 BSSID 时同名 AP 都应计入，实际=" + anyBssid.count);

        // 配置 BSSID：只认白名单，且大小写不敏感。
        WifiNearbyPresence.Match strict = WifiNearbyPresence.find(observations, ssids,
                Collections.singletonList("aa:bb:cc:dd:ee:02"));
        check(strict.matched && strict.count == 1,
                "配置 BSSID 后只应命中白名单条目，实际=" + strict.count);
        check(strict.strongestRssi == -55, "应使用白名单 AP 的信号，实际=" + strict.strongestRssi);

        // 白名单全是非法值等价于未配置，不能把功能变成永远不命中。
        WifiNearbyPresence.Match invalid = WifiNearbyPresence.find(observations, ssids,
                Arrays.asList("not-a-mac", "", "  "));
        check(invalid.matched, "非法 BSSID 应被忽略而不是阻断判定");

        check(WifiNearbyPresence.sanitizeBssids(Arrays.asList(
                        "AA-BB-CC-DD-EE-02", "aa.bb.cc.dd.ee.03", "zz", null))
                        .size() == 2,
                "应规范化分隔符并丢弃非法值");
    }

    private static void requiresContinuousHitBeforePause() {
        long now = 1_000_000L;
        check(!WifiNearbyPresence.shouldPauseScan(true, true, true, 0L, now, now),
                "首次命中不能立即停扫");
        check(!WifiNearbyPresence.shouldPauseScan(true, true, true,
                        now - WifiNearbyPresence.NEARBY_STABLE_BEFORE_PAUSE_MS + 1L, now, now),
                "未满连续命中观察期不能停扫");
        check(WifiNearbyPresence.shouldPauseScan(true, true, true,
                        now - WifiNearbyPresence.NEARBY_STABLE_BEFORE_PAUSE_MS, now, now),
                "连续命中满观察期后应暂停");
        check(!WifiNearbyPresence.shouldPauseScan(false, true, true,
                        now - WifiNearbyPresence.NEARBY_STABLE_BEFORE_PAUSE_MS, now, now),
                "功能关闭时不得停扫");
        check(!WifiNearbyPresence.shouldPauseScan(true, false, true,
                        now - WifiNearbyPresence.NEARBY_STABLE_BEFORE_PAUSE_MS, now, now),
                "服务关闭时不得停扫");
        check(!WifiNearbyPresence.shouldPauseScan(true, true, false, 0L, 0L, now),
                "从未命中时不得停扫");
    }

    private static void keepsPauseDuringLostGrace() {
        long now = 2_000_000L;
        check(WifiNearbyPresence.shouldPauseScan(true, true, false,
                        now - 200_000L, now - WifiNearbyPresence.NEARBY_LOST_GRACE_MS + 1L, now),
                "命中丢失后应在宽限期内继续暂停");
        check(!WifiNearbyPresence.shouldPauseScan(true, true, false,
                        now - 200_000L, now - WifiNearbyPresence.NEARBY_LOST_GRACE_MS, now),
                "超过丢失宽限应恢复扫描");
        check(WifiNearbyPresence.NEARBY_LOST_GRACE_MS
                        > WifiNearbyPresence.NEARBY_SAMPLE_INTERVAL_MS,
                "丢失宽限必须大于采样间隔，否则每次采样间隙都会退出暂停");
        check(WifiNearbyPresence.NEARBY_STABLE_BEFORE_PAUSE_MS
                        >= WifiNearbyPresence.NEARBY_SAMPLE_INTERVAL_MS,
                "观察期不应短于采样间隔");
    }

    private static void sampleCadenceIsThrottled() {
        long now = 3_000_000L;
        check(WifiNearbyPresence.isSampleDue(0L, now), "首次应立即采样");
        check(!WifiNearbyPresence.isSampleDue(now, now), "采样间隔未到不应重复采样");
        check(WifiNearbyPresence.isSampleDue(
                        now - WifiNearbyPresence.NEARBY_SAMPLE_INTERVAL_MS + 1L, now) == false,
                "采样间隔未满不应采样");
        check(WifiNearbyPresence.isSampleDue(
                        now - WifiNearbyPresence.NEARBY_SAMPLE_INTERVAL_MS, now),
                "采样间隔已满应采样");
        check(WifiNearbyPresence.isSampleDue(now + 1_000L, now),
                "时间回拨应立即采样");
    }

    private static void outputRoundTrip() {
        check("关闭".equals(WifiNearbyPresence.describe(false, true, -50)),
                "关闭时不应宣称命中");
        check(WifiNearbyPresence.describe(true, false, -127).contains("未发现"),
                "未命中时应说明未发现");
        check(WifiNearbyPresence.describe(true, true, -62).contains("-62"),
                "命中时应给出信号强度");
        List<WifiNearbyPresence.Observation> list = new ArrayList<>();
        list.add(new WifiNearbyPresence.Observation("X", "", -70));
        check(list.get(0).ssid.equals("X"), "观测对象应保留规范化后的 SSID");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
