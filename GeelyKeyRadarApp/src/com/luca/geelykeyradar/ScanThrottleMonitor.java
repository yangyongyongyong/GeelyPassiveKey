package com.luca.geelykeyradar;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Locale;

/**
 * 最近 3 分钟蓝牙扫描频率与系统降频诊断（纯 Java）。
 *
 * Android 非特权应用无法直接读取 ScanManager 内部档位，因此通过：
 * 1) 系统后台/省电/Doze/待机分组与扫描失败次数；
 * 2) 在有车机广播的 3 分钟滑窗内对比主回调（CB）与 PendingIntent 系统代扫（PI）的真实到达节奏，
 * 识别“手机把主扫描降频成 LOW_POWER（约 5 秒周期）而 PI 仍在连续收包”的真实异常。
 */
final class ScanThrottleMonitor {
    static final long WINDOW_MS = 180_000L;
    private static final long MIN_SAMPLE_GAP_NS = 5_000_000L;
    private static final long AUX_LEAD_MATCH_WINDOW_NS = 1_200_000_000L;

    enum Level {
        NORMAL,
        NO_VEHICLE_SIGNAL,
        BOTH_SLOW,
        PRIMARY_THROTTLED,
        SYSTEM_LIMITED
    }

    static final class Hit {
        final long monoMs;
        final long sampleNanos;

        Hit(long monoMs, long sampleNanos) {
            this.monoMs = monoMs;
            this.sampleNanos = sampleNanos;
        }
    }

    static final class Result {
        final Level level;
        final String title;
        final String summary;
        final String diagnostic;
        final int cbCount;
        final int piCount;
        final int auxLeadCount;
        final long cbMedianMs;
        final long cbMaxGapMs;
        final long piMedianMs;
        final int restarts3m;
        final int failures3m;

        Result(Level level, String title, String summary, String diagnostic,
               int cbCount, int piCount, int auxLeadCount,
               long cbMedianMs, long cbMaxGapMs, long piMedianMs,
               int restarts3m, int failures3m) {
            this.level = level;
            this.title = title;
            this.summary = summary;
            this.diagnostic = diagnostic;
            this.cbCount = cbCount;
            this.piCount = piCount;
            this.auxLeadCount = auxLeadCount;
            this.cbMedianMs = cbMedianMs;
            this.cbMaxGapMs = cbMaxGapMs;
            this.piMedianMs = piMedianMs;
            this.restarts3m = restarts3m;
            this.failures3m = failures3m;
        }

        boolean isWarning() {
            return level == Level.PRIMARY_THROTTLED || level == Level.SYSTEM_LIMITED;
        }
    }

    private final ArrayDeque<Hit> primaryHits = new ArrayDeque<>();
    private final ArrayDeque<Hit> auxHits = new ArrayDeque<>();
    private final ArrayDeque<Long> restarts = new ArrayDeque<>();
    private final ArrayDeque<Long> failures = new ArrayDeque<>();
    private long lastPrimaryNanos;
    private long lastAuxNanos;

    synchronized void recordPrimaryPacket(long sampleNanos, long nowMs) {
        prune(nowMs);
        if (sampleNanos <= 0L || nowMs <= 0L) return;
        if (lastPrimaryNanos > 0L && sampleNanos <= lastPrimaryNanos + MIN_SAMPLE_GAP_NS) return;
        lastPrimaryNanos = sampleNanos;
        primaryHits.addLast(new Hit(nowMs, sampleNanos));
    }

    synchronized void recordAuxPacket(long sampleNanos, long nowMs) {
        prune(nowMs);
        if (sampleNanos <= 0L || nowMs <= 0L) return;
        if (lastAuxNanos > 0L && sampleNanos <= lastAuxNanos + MIN_SAMPLE_GAP_NS) return;
        lastAuxNanos = sampleNanos;
        auxHits.addLast(new Hit(nowMs, sampleNanos));
    }

    synchronized void recordWatchdogRestart(long nowMs) {
        prune(nowMs);
        if (nowMs > 0L) restarts.addLast(nowMs);
    }

    synchronized void recordScanFailure(long nowMs) {
        prune(nowMs);
        if (nowMs > 0L) failures.addLast(nowMs);
    }

    synchronized void reset() {
        primaryHits.clear();
        auxHits.clear();
        restarts.clear();
        failures.clear();
        lastPrimaryNanos = 0L;
        lastAuxNanos = 0L;
    }

    synchronized Result evaluate(long nowMs, String requestedScanPowerMode,
                                 BackgroundRestrictionPolicy.Input restrictions) {
        prune(nowMs);
        String reqMode = requestedScanPowerMode == null || requestedScanPowerMode.isEmpty()
                ? "LOW_LATENCY" : requestedScanPowerMode;
        BackgroundRestrictionPolicy.Input sys = restrictions == null
                ? new BackgroundRestrictionPolicy.Input() : restrictions;
        int cbCount = primaryHits.size();
        int piCount = auxHits.size();
        long[] cbStats = intervalStats(primaryHits);
        long[] piStats = intervalStats(auxHits);
        long cbMedian = cbStats[0];
        long cbMax = cbStats[1];
        long piMedian = piStats[0];
        long piMax = piStats[1];
        int auxLeadCount = countAuxLeads();
        int restarts3m = restarts.size();
        int failures3m = failures.size();

        boolean sysLimited = !sys.batteryWhitelisted
                || sys.backgroundRestricted
                || sys.powerSaveMode
                || sys.deviceIdleMode
                || (sys.lowPowerStandbyEnabled && !sys.lowPowerStandbyExempt)
                || sys.appStandbyBucket >= BackgroundRestrictionPolicy.BUCKET_RARE
                || failures3m > 0;

        boolean primaryThrottled = (piCount >= 2 && cbCount == 0)
                || (auxLeadCount >= 2 && (cbCount == 0 || cbMax >= 4_000L || piCount >= cbCount * 2))
                || (cbMedian >= 4_200L && piMedian > 0L && piMedian <= 2_800L);

        boolean bothSlow = !primaryThrottled
                && cbCount >= 3 && piCount >= 3
                && cbMedian >= 3_500L && piMedian >= 3_500L;

        Level level;
        String title;
        String summary;
        if (sysLimited) {
            level = Level.SYSTEM_LIMITED;
            title = "⚠ 手机存在扫描/后台限制";
            summary = buildSystemLimitSummary(sys, failures3m, cbCount, piCount, reqMode);
        } else if (primaryThrottled) {
            level = Level.PRIMARY_THROTTLED;
            if ("BALANCED".equals(reqMode) || "LOW_POWER".equals(reqMode)) {
                title = "当前处于低频扫描";
                summary = String.format(Locale.ROOT,
                        "最近 3 分钟：低频扫描（%s），主扫 %d 包、代扫 %d 包；靠近或离开 Wi-Fi 将切回全速。",
                        reqMode, cbCount, piCount);
            } else {
                title = "⚠ 手机疑似降低主扫描频率";
                summary = String.format(Locale.ROOT,
                        "最近 3 分钟：请求 %s，但主扫仅 %d 包%s；PI 系统代扫收到 %d 包%s（漏包 %d 次）。",
                        reqMode,
                        cbCount,
                        cbMax > 0L ? String.format(Locale.ROOT, "（最大间隔 %.1fs）", cbMax / 1000.0) : "",
                        piCount,
                        piMedian > 0L ? String.format(Locale.ROOT, "（中位 %.1fs）", piMedian / 1000.0) : "",
                        auxLeadCount);
            }
        } else if (bothSlow) {
            level = Level.BOTH_SLOW;
            title = "双路收包均偏慢（偏像车机慢播）";
            summary = String.format(Locale.ROOT,
                    "最近 3 分钟：主扫 %d 包（中位 %.1fs）、PI 代扫 %d 包（中位 %.1fs），更像车机广播周期长或遮挡。",
                    cbCount, cbMedian / 1000.0, piCount, piMedian / 1000.0);
        } else if (cbCount > 0 || piCount > 0) {
            level = Level.NORMAL;
            title = "扫描频率正常";
            summary = String.format(Locale.ROOT,
                    "最近 3 分钟：主扫 %d 包%s · 代扫 %d 包 · 请求 %s · 系统无限制（重建 %d 次）。",
                    cbCount,
                    cbMedian > 0L ? String.format(Locale.ROOT, "（中位 %.1fs）", cbMedian / 1000.0) : "",
                    piCount,
                    reqMode,
                    restarts3m);
        } else {
            level = Level.NO_VEHICLE_SIGNAL;
            title = "最近 3 分钟无本车广播";
            summary = String.format(Locale.ROOT,
                    "最近 3 分钟：未在车旁（无本车信号，不能单凭零回调判定降频）· 系统无限制（分桶 %d）· 请求 %s · 重建 %d 次。",
                    sys.appStandbyBucket, reqMode, restarts3m);
        }

        String diagnostic = String.format(Locale.ROOT,
                "level=%s req=%s cb=%d/%d/%d pi=%d/%d/%d aux_lead=%d restarts3m=%d failures3m=%d sys_save=%s idle=%s bg_rest=%s bucket=%d",
                level.name(), reqMode,
                cbCount, cbMedian, cbMax,
                piCount, piMedian, piMax,
                auxLeadCount, restarts3m, failures3m,
                sys.powerSaveMode, sys.deviceIdleMode, sys.backgroundRestricted, sys.appStandbyBucket);

        return new Result(level, title, summary, diagnostic,
                cbCount, piCount, auxLeadCount, cbMedian, cbMax, piMedian, restarts3m, failures3m);
    }

    private String buildSystemLimitSummary(BackgroundRestrictionPolicy.Input sys, int failures3m,
                                           int cbCount, int piCount, String reqMode) {
        StringBuilder reasons = new StringBuilder();
        if (sys.powerSaveMode) appendReason(reasons, "系统省电模式已开");
        if (sys.deviceIdleMode) appendReason(reasons, "深度 Doze 休眠");
        if (sys.backgroundRestricted) appendReason(reasons, "后台已受限");
        if (!sys.batteryWhitelisted) appendReason(reasons, "未加电池白名单");
        if (sys.lowPowerStandbyEnabled && !sys.lowPowerStandbyExempt) appendReason(reasons, "低电待机未豁免");
        if (sys.appStandbyBucket >= BackgroundRestrictionPolicy.BUCKET_RARE) {
            appendReason(reasons, "待机分桶受限(" + sys.appStandbyBucket + ")");
        }
        if (failures3m > 0) appendReason(reasons, "扫描失败 " + failures3m + " 次");
        return String.format(Locale.ROOT,
                "最近 3 分钟：%s；主扫 %d 包、代扫 %d 包（请求 %s）。",
                reasons.toString(), cbCount, piCount, reqMode);
    }

    private static void appendReason(StringBuilder sb, String item) {
        if (sb.length() > 0) sb.append("、");
        sb.append(item);
    }

    private int countAuxLeads() {
        int leads = 0;
        for (Hit aux : auxHits) {
            boolean matchedByPrimary = false;
            for (Hit pri : primaryHits) {
                if (Math.abs(pri.sampleNanos - aux.sampleNanos) <= AUX_LEAD_MATCH_WINDOW_NS) {
                    matchedByPrimary = true;
                    break;
                }
            }
            if (!matchedByPrimary) leads++;
        }
        return leads;
    }

    private static long[] intervalStats(ArrayDeque<Hit> hits) {
        if (hits.size() < 2) return new long[]{-1L, -1L};
        long[] gaps = new long[hits.size() - 1];
        long prev = -1L;
        int idx = 0;
        long max = 0L;
        for (Hit h : hits) {
            if (prev > 0L && h.monoMs >= prev) {
                long g = h.monoMs - prev;
                gaps[idx++] = g;
                if (g > max) max = g;
            }
            prev = h.monoMs;
        }
        if (idx == 0) return new long[]{-1L, -1L};
        long[] valid = Arrays.copyOf(gaps, idx);
        Arrays.sort(valid);
        return new long[]{valid[valid.length / 2], max};
    }

    private void prune(long nowMs) {
        if (nowMs <= 0L) return;
        long cutoff = nowMs - WINDOW_MS;
        while (!primaryHits.isEmpty() && primaryHits.peekFirst().monoMs < cutoff) primaryHits.removeFirst();
        while (!auxHits.isEmpty() && auxHits.peekFirst().monoMs < cutoff) auxHits.removeFirst();
        while (!restarts.isEmpty() && restarts.peekFirst() < cutoff) restarts.removeFirst();
        while (!failures.isEmpty() && failures.peekFirst() < cutoff) failures.removeFirst();
    }
}
