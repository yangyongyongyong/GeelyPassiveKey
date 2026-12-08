package com.luca.geelykeyradar;

/** 正常广播节奏统计的去重、分位数和结论边界。 */
public final class SignalCadenceTrackerTest {
    public static void main(String[] args) {
        deduplicatesBurstsAndOutOfOrder();
        computesMedianAndP90();
        verdictTracksSlowAdvertising();
        resetClearsEverything();
        System.out.println("SignalCadenceTrackerTest passed");
    }

    private static void deduplicatesBurstsAndOutOfOrder() {
        SignalCadenceTracker tracker = new SignalCadenceTracker();
        long base = 1_000_000_000L;
        check(tracker.record(base), "首包应接受");
        check(!tracker.record(base + 1_000_000L), "5ms内重复回调应忽略");
        check(!tracker.record(base - 1_000_000L), "乱序样本应忽略");
        check(tracker.record(base + 101_000_000L), "新事件应接受");
        check(tracker.sampleCount() == 1, "只应产生一个有效间隔");
    }

    private static void computesMedianAndP90() {
        SignalCadenceTracker tracker = new SignalCadenceTracker();
        long now = 0L;
        long[] intervals = {100, 110, 120, 130, 140, 150, 160, 170, 180, 900};
        tracker.record(now += 1_000_000L);
        for (long interval : intervals) {
            tracker.record(now += interval * 1_000_000L);
        }
        check(tracker.medianMs() == 150L, "偶数样本中位应取上半区，实际=" + tracker.medianMs());
        check(tracker.p90Ms() == 180L, "P90应按排序后的第90百分位计算，实际=" + tracker.p90Ms());
    }

    private static void verdictTracksSlowAdvertising() {
        SignalCadenceTracker tracker = new SignalCadenceTracker();
        long now = 0L;
        tracker.record(now += 1_000_000L);
        tracker.record(now += 2_200_000_000L);
        tracker.record(now += 2_200_000_000L);
        tracker.record(now += 2_200_000_000L);
        check(tracker.verdict().contains("偏长"), "2.2秒周期应判为偏长");
        check(tracker.diagnostic().contains("median_ms=2200"), "诊断应带中位数");
        tracker.reset();
        check(tracker.sampleCount() == 0 && tracker.medianMs() == -1L, "重置必须清空");
    }

    private static void resetClearsEverything() {
        SignalCadenceTracker tracker = new SignalCadenceTracker();
        tracker.record(1_000_000_000L);
        tracker.record(1_500_000_000L);
        tracker.reset();
        check(tracker.display().contains("样本不足"), "重置后界面应回到等待样本");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
