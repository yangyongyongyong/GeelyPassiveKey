package com.luca.geelykeyradar;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 「附近存在指定 Wi-Fi」判定策略（纯 Java）。
 *
 * 与 {@link WifiPausePolicy} 的「已连接」策略是两条独立通道：本策略只看
 * {@code WifiManager.getScanResults()} 里**是否出现过**目标网络，不要求连接、也不需要密码。
 *
 * 这类判定是尽力而为（best effort）：楼上/隔壁同名网络、路过热点、缓存陈旧都会造成误判，
 * 系统缓存里没有该 AP 时又会漏判。因此这里叠了三层保守设计：
 * <ol>
 *   <li><b>连续命中观察期</b>：必须连续多个采样周期都看到目标网络才允许暂停，单次命中不算；</li>
 *   <li><b>信号门限</b>：命中的 AP 太弱（默认 -85 dBm 以下）时视为隔壁/远处网络，不计入命中；</li>
 *   <li><b>BSSID 可选匹配</b>：同一 SSID 但 BSSID 不在白名单时，只有在用户没配 BSSID 时才接受。</li>
 * </ol>
 * 本类不依赖 Android，便于单测。
 */
final class WifiNearbyPresence {

    /** 连续命中需要维持的时长，避免路过热点就停扫。 */
    static final long NEARBY_STABLE_BEFORE_PAUSE_MS = 60_000L;
    /** 两次近距离采样之间的最小间隔；系统缓存不会更快更新。 */
    static final long NEARBY_SAMPLE_INTERVAL_MS = 30_000L;
    /** 命中丢失后仍保留暂停的时长，容忍 AP 短暂不入缓存。 */
    static final long NEARBY_LOST_GRACE_MS = 180_000L;
    /** 低于该强度的同名 AP 视为隔壁/远处，不参与判定。 */
    static final int NEARBY_MIN_RSSI_DBM = -85;

    private WifiNearbyPresence() {
    }

    /** 一条扫描到的 AP 记录，仅保留判定需要的字段。 */
    static final class Observation {
        final String ssid;
        final String bssid;
        final int rssi;

        Observation(String ssid, String bssid, int rssi) {
            this.ssid = WifiPausePolicy.normalizeSsid(ssid);
            this.bssid = bssid == null ? "" : bssid.trim().toLowerCase(Locale.ROOT);
            this.rssi = rssi;
        }
    }

    /** 判定结果：是否命中 + 命中的最强信号 + 命中条目数。 */
    static final class Match {
        final boolean matched;
        final int strongestRssi;
        final int count;

        Match(boolean matched, int strongestRssi, int count) {
            this.matched = matched;
            this.strongestRssi = strongestRssi;
            this.count = count;
        }

        static Match none() {
            return new Match(false, -127, 0);
        }
    }

    /**
     * 在扫描结果里查找目标网络。
     *
     * 只有当 AP 的 SSID 命中名单、且信号不低于门限时才算命中；配置了 BSSID 时必须同时命中 BSSID。
     */
    static Match find(Collection<Observation> observations,
                      Collection<String> targetSsids,
                      Collection<String> targetBssids) {
        if (observations == null || observations.isEmpty()) return Match.none();
        List<String> ssids = WifiPausePolicy.sanitizeSsidList(targetSsids);
        if (ssids.isEmpty()) return Match.none();
        Set<String> bssids = sanitizeBssids(targetBssids);
        int strongest = -127;
        int count = 0;
        for (Observation observation : observations) {
            if (observation == null || observation.ssid.isEmpty()) continue;
            if (!containsSsid(ssids, observation.ssid)) continue;
            if (!bssids.isEmpty() && !bssids.contains(observation.bssid)) continue;
            if (observation.rssi < NEARBY_MIN_RSSI_DBM) continue;
            count++;
            if (observation.rssi > strongest) strongest = observation.rssi;
        }
        return count == 0 ? Match.none() : new Match(true, strongest, count);
    }

    /** BSSID 统一为小写并去掉空值，避免用户输入大小写不一致导致永不命中。 */
    static Set<String> sanitizeBssids(Collection<String> raw) {
        Set<String> unique = new LinkedHashSet<>();
        if (raw != null) {
            for (String item : raw) {
                if (item == null) continue;
                String value = item.trim().toLowerCase(Locale.ROOT)
                        .replace('-', ':').replace('.', ':');
                if (value.isEmpty()) continue;
                if (!value.matches("[0-9a-f]{2}(:[0-9a-f]{2}){5}")) continue;
                unique.add(value);
            }
        }
        return unique;
    }

    private static boolean containsSsid(List<String> configured, String ssid) {
        for (String candidate : configured) {
            if (candidate.equals(ssid)) return true;
        }
        return false;
    }

    /**
     * 是否应因「附近存在指定 Wi-Fi」暂停扫描。
     *
     * @param enabled       功能总开关
     * @param serviceEnabled 无感进出总开关
     * @param hit           本次采样是否命中
     * @param hitSinceMs    连续命中的起点；未命中时为 0
     * @param lastSeenAtMs  最近一次命中的时刻
     * @param nowMs         当前单调时间
     */
    static boolean shouldPauseScan(boolean enabled, boolean serviceEnabled,
                                   boolean hit, long hitSinceMs, long lastSeenAtMs,
                                   long nowMs) {
        if (!enabled || !serviceEnabled) return false;
        if (hit) {
            if (hitSinceMs <= 0L || nowMs < hitSinceMs) return false;
            return nowMs - hitSinceMs >= NEARBY_STABLE_BEFORE_PAUSE_MS;
        }
        // 已经命中过：在宽限期内继续保持暂停，容忍 AP 短暂不入系统缓存。
        if (lastSeenAtMs <= 0L || nowMs < lastSeenAtMs) return false;
        return nowMs - lastSeenAtMs < NEARBY_LOST_GRACE_MS;
    }

    /** 采样是否到期；系统扫描缓存不会更快刷新，过密采样只会烧电。 */
    static boolean isSampleDue(long lastSampleAtMs, long nowMs) {
        if (lastSampleAtMs <= 0L) return true;
        if (nowMs < lastSampleAtMs) return true;
        return nowMs - lastSampleAtMs >= NEARBY_SAMPLE_INTERVAL_MS;
    }

    /** 生成给用户看的一行说明，明确这是尽力而为的判定。 */
    static String describe(boolean enabled, boolean hit, int strongestRssi) {
        if (!enabled) return "关闭";
        if (!hit) return "附近未发现名单内 Wi-Fi";
        return "附近发现名单内 Wi-Fi（" + strongestRssi + " dBm）";
    }

    static List<String> emptyList() {
        return new ArrayList<>();
    }
}
