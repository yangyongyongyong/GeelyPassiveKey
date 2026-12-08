package com.luca.geelykeyradar;

import java.util.Arrays;
import java.util.Locale;

/**
 * 本车广播到达节奏的轻量滚动统计（纯 Java）。
 *
 * 与临时“广播周期测试”不同，它只被动记录正常链路，用于判断解锁慢时
 * 是否先卡在等待广播。样本按采集纳秒去重，不做任何车控决策。
 */
final class SignalCadenceTracker {
    static final int WINDOW = 32;
    static final long MIN_INTERVAL_NS = 5_000_000L;

    private final long[] intervals = new long[WINDOW];
    private int count;
    private int next;
    private long lastNanos;

    boolean record(long sampleNanos) {
        if (sampleNanos <= 0L) return false;
        if (lastNanos > 0L && sampleNanos <= lastNanos + MIN_INTERVAL_NS) return false;
        if (lastNanos > 0L) {
            intervals[next] = sampleNanos - lastNanos;
            next = (next + 1) % WINDOW;
            if (count < WINDOW) count++;
        }
        lastNanos = sampleNanos;
        return true;
    }

    void reset() {
        count = 0;
        next = 0;
        lastNanos = 0L;
        Arrays.fill(intervals, 0L);
    }

    int sampleCount() {
        return count;
    }

    long medianMs() {
        if (count == 0) return -1L;
        long[] sorted = sorted();
        return Math.round(sorted[sorted.length / 2] / 1_000_000.0);
    }

    long p90Ms() {
        if (count == 0) return -1L;
        long[] sorted = sorted();
        int index = Math.max(0, Math.min(sorted.length - 1,
                (int) Math.ceil(sorted.length * 0.9) - 1));
        return Math.round(sorted[index] / 1_000_000.0);
    }

    String verdict() {
        if (count < 3) return "样本不足";
        long median = medianMs();
        if (median >= 2000L) return "广播周期偏长";
        if (median >= 1000L) return "广播约1秒";
        if (median > 500L) return "广播周期中等";
        return "广播较连续";
    }

    String diagnostic() {
        return "samples=" + count + " median_ms=" + medianMs()
                + " p90_ms=" + p90Ms() + " verdict="
                + verdict().replace(' ', '_');
    }

    String display() {
        if (count < 3) return "本车广播节奏：样本不足（" + count + "/32）";
        return String.format(Locale.ROOT, "本车广播节奏：中位 %d ms · P90 %d ms · %s",
                medianMs(), p90Ms(), verdict());
    }

    private long[] sorted() {
        long[] copy = Arrays.copyOf(intervals, count);
        Arrays.sort(copy);
        return copy;
    }
}
