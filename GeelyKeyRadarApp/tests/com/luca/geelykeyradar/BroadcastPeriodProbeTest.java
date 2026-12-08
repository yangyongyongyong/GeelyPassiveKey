package com.luca.geelykeyradar;

/** 本车广播周期探针的去重、分位数和漏包判断纯 Java 回归。 */
public final class BroadcastPeriodProbeTest {
    public static void main(String[] args) {
        burstCallbacksCountAsOneEvent();
        intervalsProduceExpectedStatistics();
        shortWindowDoesNotClaimPreciseConfiguration();
        finishIsIdempotentAndPreservesResult();
        outOfOrderSamplesAreRejected();
        System.out.println("BroadcastPeriodProbeTest passed");
    }

    private static void burstCallbacksCountAsOneEvent() {
        BroadcastPeriodProbe probe = BroadcastPeriodProbe.create();
        probe.start(0L);
        check(probe.record(1_000_000_000L), "首包应接纳");
        check(!probe.record(1_001_000_000L), "1ms内同事件重复回调应去重");
        check(!probe.record(1_004_999_999L), "5ms内同事件重复回调应去重");
        check(probe.record(1_250_000_000L), "250ms后的新事件应接纳");
        BroadcastPeriodProbe.Result result = probe.finish(1_500_000_000L, "duration_elapsed");
        check(result.rawCallbacks == 4 && result.eventCount == 2,
                "原始回调和去重事件必须分开计数");
        check(result.duplicateBurstCallbacks == 2, "突发重复回调应计数");
        check(result.intervalCount == 1 && result.medianMs == 250L,
                "去重后的事件间隔应参与统计");
    }

    private static void intervalsProduceExpectedStatistics() {
        BroadcastPeriodProbe probe = BroadcastPeriodProbe.create();
        probe.start(0L);
        long base = 5_000_000_000L;
        long[] intervals = {100L, 110L, 120L, 800L, 100L, 130L, 120L, 900L, 110L};
        long nanos = base;
        probe.record(nanos);
        for (long interval : intervals) {
            nanos += interval * 1_000_000L;
            probe.record(nanos);
        }
        BroadcastPeriodProbe.Result result = probe.finish(10_000_000_000L, "duration_elapsed");
        check(result.eventCount == 10 && result.intervalCount == 9,
                "十个事件应形成九个间隔");
        check(result.minMs == 100L && result.maxMs == 900L,
                "最小最大间隔应正确");
        check(result.medianMs == 120L, "中位周期应为120ms");
        check(result.p90Ms == 900L, "P90应捕获长间隔");
        check(result.longGaps >= 2 && result.suspectedMissing >= 8,
                "明显长间隔和疑似漏包应被标出");
        check(result.verdict.contains("长间隔") || result.verdict.contains("偏长"),
                "存在长空档时结论必须提示风险");
    }

    private static void shortWindowDoesNotClaimPreciseConfiguration() {
        BroadcastPeriodProbe probe = BroadcastPeriodProbe.create();
        probe.start(0L);
        probe.record(1_000_000_000L);
        probe.record(2_000_000_000L);
        BroadcastPeriodProbe.Result result = probe.finish(3_000_000_000L, "user_stopped");
        check(result.verdict.contains("样本不足"),
                "两个以下间隔不得宣称精确广播配置");
        check(result.stopReason.equals("user_stopped"), "结束原因必须保留");
    }

    private static void finishIsIdempotentAndPreservesResult() {
        BroadcastPeriodProbe probe = BroadcastPeriodProbe.create();
        probe.start(0L);
        probe.record(1_000_000_000L);
        probe.record(1_300_000_000L);
        BroadcastPeriodProbe.Result first = probe.finish(2_000_000_000L, "duration_elapsed");
        BroadcastPeriodProbe.Result second = probe.finish(3_000_000_000L, "user_stopped");
        check(first == second && !second.active, "重复结束必须返回同一结果");
        check(second.stopReason.equals("duration_elapsed"), "重复结束不能改写原结果");
    }

    private static void outOfOrderSamplesAreRejected() {
        BroadcastPeriodProbe probe = BroadcastPeriodProbe.create();
        probe.start(0L);
        probe.record(2_000_000_000L);
        check(!probe.record(1_500_000_000L), "乱序扫描时间戳不能污染周期");
        BroadcastPeriodProbe.Result result = probe.finish(3_000_000_000L, "duration_elapsed");
        check(result.outOfOrderCallbacks == 1 && result.eventCount == 1,
                "乱序回调只计数，不进入事件样本");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
