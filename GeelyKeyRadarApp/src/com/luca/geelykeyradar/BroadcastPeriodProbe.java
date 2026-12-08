package com.luca.geelykeyradar;

import java.util.Arrays;
import java.util.Locale;

/**
 * 本车 BLE 广播周期临时测试（纯 Java）。
 *
 * 统计 Android 扫描器实际投递的本车广播事件间隔，而不是宣称车机芯片配置值。
 * 同一扫描事件可能同时带 ADV/SCAN_RSP 多次回调，5ms 内按一次事件去重。
 */
final class BroadcastPeriodProbe {
    static final long DEFAULT_DURATION_MS = 20_000L;
    static final long BURST_DEDUPE_NS = 5_000_000L;
    static final int MAX_EVENTS = 2048;

    private boolean active;
    private long startedAtMonoMs;
    private long endedAtMonoMs;
    private long lastEventNanos = -1L;
    private long[] eventNanos = new long[64];
    private int eventCount;
    private int rawCallbacks;
    private int duplicateBurstCallbacks;
    private int outOfOrderCallbacks;
    private Result lastResult = Result.none();

    /** 结束原因只用于界面和日志，不参与统计。 */
    static final class Result {
        final boolean active;
        final long durationMs;
        final int rawCallbacks;
        final int eventCount;
        final int intervalCount;
        final int duplicateBurstCallbacks;
        final int outOfOrderCallbacks;
        final long minMs;
        final long averageMs;
        final long medianMs;
        final long p90Ms;
        final long maxMs;
        final int longGaps;
        final int suspectedMissing;
        final String verdict;
        final String stopReason;

        private Result(boolean active, long durationMs, int rawCallbacks, int eventCount,
                       int intervalCount, int duplicateBurstCallbacks, int outOfOrderCallbacks,
                       long minMs, long averageMs, long medianMs, long p90Ms, long maxMs,
                       int longGaps, int suspectedMissing, String verdict, String stopReason) {
            this.active = active;
            this.durationMs = durationMs;
            this.rawCallbacks = rawCallbacks;
            this.eventCount = eventCount;
            this.intervalCount = intervalCount;
            this.duplicateBurstCallbacks = duplicateBurstCallbacks;
            this.outOfOrderCallbacks = outOfOrderCallbacks;
            this.minMs = minMs;
            this.averageMs = averageMs;
            this.medianMs = medianMs;
            this.p90Ms = p90Ms;
            this.maxMs = maxMs;
            this.longGaps = longGaps;
            this.suspectedMissing = suspectedMissing;
            this.verdict = verdict == null ? "" : verdict;
            this.stopReason = stopReason == null ? "" : stopReason;
        }

        static Result none() {
            return new Result(false, 0L, 0, 0, 0, 0, 0,
                    -1L, -1L, -1L, -1L, -1L, 0, 0, "尚未测试", "");
        }

        /** 供日志使用的稳定单行字段，不包含 MAC 原文。 */
        String diagnostic() {
            return "duration_ms=" + durationMs + " raw_callbacks=" + rawCallbacks
                    + " unique_events=" + eventCount + " intervals=" + intervalCount
                    + " duplicate_bursts=" + duplicateBurstCallbacks
                    + " out_of_order=" + outOfOrderCallbacks
                    + " min_ms=" + minMs + " average_ms=" + averageMs
                    + " median_ms=" + medianMs + " p90_ms=" + p90Ms + " max_ms=" + maxMs
                    + " long_gaps=" + longGaps + " suspected_missing=" + suspectedMissing
                    + " verdict=" + verdict.replace(' ', '_')
                    + " stop_reason=" + stopReason;
        }
    }

    /** 开始新测试，清空上一轮样本和结果。 */
    void start(long nowMonoMs) {
        active = true;
        startedAtMonoMs = nowMonoMs;
        endedAtMonoMs = 0L;
        lastEventNanos = -1L;
        eventCount = 0;
        rawCallbacks = 0;
        duplicateBurstCallbacks = 0;
        outOfOrderCallbacks = 0;
        lastResult = Result.none();
    }

    boolean isActive() {
        return active;
    }

    /**
     * 记录一次已确认属于本车的扫描回调。
     * 返回 true 表示它是新的广播事件；同一物理事件的重复回调不进入间隔统计。
     */
    boolean record(long sampleMonoNanos) {
        if (!active) return false;
        rawCallbacks++;
        if (sampleMonoNanos <= 0L) return false;
        if (lastEventNanos > 0L && sampleMonoNanos <= lastEventNanos) {
            outOfOrderCallbacks++;
            return false;
        }
        if (lastEventNanos > 0L && sampleMonoNanos - lastEventNanos < BURST_DEDUPE_NS) {
            duplicateBurstCallbacks++;
            return false;
        }
        append(sampleMonoNanos);
        lastEventNanos = sampleMonoNanos;
        return true;
    }

    /** 当前窗口的实时结果；每500ms刷新界面时不会修改样本。 */
    Result snapshot(long nowMonoMs) {
        if (!active) return lastResult;
        return calculate(true, Math.max(0L, nowMonoMs - startedAtMonoMs), "");
    }

    /** 结束测试并固化结果；重复结束返回上一份结果。 */
    Result finish(long nowMonoMs, String reason) {
        if (!active) return lastResult;
        active = false;
        endedAtMonoMs = nowMonoMs;
        lastResult = calculate(false, Math.max(0L, endedAtMonoMs - startedAtMonoMs), reason);
        return lastResult;
    }

    Result lastResult() {
        return lastResult;
    }

    /** 首页/维护页展示文本，包含样本量、周期分位数和结论。 */
    static String displayText(Result result, String targetFingerprint, long nowMonoMs,
                              long defaultDurationMs) {
        // nowMonoMs 预留给调用方统一时钟；当前统计不修改样本，只使用结果中已固化的时长。
        Result value = result == null ? Result.none() : result;
        String target = targetFingerprint == null || targetFingerprint.isEmpty()
                ? "unavailable" : targetFingerprint;
        if (value.rawCallbacks == 0 && value.eventCount == 0 && !value.active) {
            return "尚未测试\n将临时暂停自动唤醒/车控 " + (defaultDurationMs / 1000L)
                    + " 秒，只统计本车广播";
        }
        String state = value.active ? "测试中" : "测试完成";
        String duration = String.format(Locale.ROOT, "%.1f", value.durationMs / 1000.0);
        StringBuilder text = new StringBuilder();
        text.append(state).append(" · ").append(duration).append(" / ")
                .append(String.format(Locale.ROOT, "%.1f", defaultDurationMs / 1000.0))
                .append(" 秒 · 本车 addr_id=").append(target);
        text.append("\n原始回调 ").append(value.rawCallbacks)
                .append(" · 去重事件 ").append(value.eventCount)
                .append(" · 有效间隔 ").append(value.intervalCount);
        if (value.intervalCount > 0) {
            text.append("\n平均 ").append(value.averageMs).append(" ms · 中位 ")
                    .append(value.medianMs).append(" ms · P90 ").append(value.p90Ms)
                    .append(" ms · 最大 ").append(value.maxMs).append(" ms");
            text.append("\n明显长间隔 ").append(value.longGaps)
                    .append(" 次 · 疑似漏包 ").append(value.suspectedMissing).append(" 次");
        }
        text.append("\n结论：").append(value.verdict);
        if (!value.active && !value.stopReason.isEmpty()) {
            text.append(" · 结束原因：").append(stopReasonLabel(value.stopReason));
        }
        return text.toString();
    }

    private void append(long sampleNanos) {
        if (eventCount >= MAX_EVENTS) return;
        if (eventCount == eventNanos.length) {
            eventNanos = Arrays.copyOf(eventNanos, Math.min(MAX_EVENTS, eventNanos.length * 2));
        }
        eventNanos[eventCount++] = sampleNanos;
    }

    private Result calculate(boolean running, long durationMs, String reason) {
        int intervalCount = Math.max(0, eventCount - 1);
        long[] intervals = new long[intervalCount];
        for (int index = 1; index < eventCount; index++) {
            // 四舍五入到毫秒，避免 249.999ms 被截断成249ms。
            intervals[index - 1] = Math.round(
                    (eventNanos[index] - eventNanos[index - 1]) / 1_000_000.0);
        }
        if (intervalCount == 0) {
            String verdict = eventCount == 0 ? "尚未收到本车广播" : "广播样本不足，请继续测试";
            return new Result(running, durationMs, rawCallbacks, eventCount, 0,
                    duplicateBurstCallbacks, outOfOrderCallbacks,
                    -1L, -1L, -1L, -1L, -1L, 0, 0, verdict, reason);
        }
        Arrays.sort(intervals);
        long min = intervals[0];
        long max = intervals[intervalCount - 1];
        long sum = 0L;
        for (long interval : intervals) sum += interval;
        long average = Math.round(sum / (double) intervalCount);
        long median = percentile(intervals, 50);
        long p90 = percentile(intervals, 90);
        // 用中位的 2.5 倍或中位 + 800ms 中较小者识别明显长空档；慢广播也能暴露漏包。
        long gapThreshold = Math.min(median * 5L / 2L, median + 800L);
        int longGaps = 0;
        int suspectedMissing = 0;
        // 排序后会丢掉原始顺序，因此单独重扫原始事件，避免把长间隔误配给错误基准。
        for (int index = 1; index < eventCount; index++) {
            long interval = Math.round(
                    (eventNanos[index] - eventNanos[index - 1]) / 1_000_000.0);
            if (interval > gapThreshold) longGaps++;
            if (median >= 20L) {
                long packets = Math.round(interval / (double) median);
                suspectedMissing += (int) Math.max(0L, packets - 1L);
            }
        }
        String verdict;
        if (intervalCount < 3) {
            verdict = "样本不足，至少再测一轮";
        } else if (median >= 2000L) {
            verdict = "接收周期偏长（中位 ≥ 2 秒）";
        } else if (longGaps > 0 || p90 >= Math.min(median * 5L / 2L, median + 800L)) {
            verdict = "存在明显长间隔，可能是广播稀疏、扫描占空比或漏包";
        } else if (median <= 500L) {
            verdict = "接收较连续；若解锁仍慢，下一瓶颈更可能在官方鉴权或通知就绪";
        } else {
            verdict = "周期中等，未发现明显长空档";
        }
        return new Result(running, durationMs, rawCallbacks, eventCount, intervalCount,
                duplicateBurstCallbacks, outOfOrderCallbacks, min, average, median, p90, max,
                longGaps, suspectedMissing, verdict, reason);
    }

    private static long percentile(long[] sorted, int percent) {
        if (sorted.length == 0) return -1L;
        int rank = (int) Math.ceil(percent / 100.0 * sorted.length);
        return sorted[Math.max(0, Math.min(sorted.length - 1, rank - 1))];
    }

    private static String stopReasonLabel(String reason) {
        if ("duration_elapsed".equals(reason)) return "测试时间到";
        if ("user_stopped".equals(reason)) return "用户提前结束";
        if ("official_connected".equals(reason)) return "官方钥匙已连接，车机通常停止广播";
        if ("bluetooth_off".equals(reason)) return "蓝牙已关闭";
        if ("service_disabled".equals(reason)) return "服务总开关已关闭";
        if ("service_destroyed".equals(reason)) return "服务停止";
        return reason;
    }

    private BroadcastPeriodProbe() {
    }

    static BroadcastPeriodProbe create() {
        return new BroadcastPeriodProbe();
    }
}
