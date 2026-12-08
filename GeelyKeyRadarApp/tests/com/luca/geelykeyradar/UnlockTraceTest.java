package com.luca.geelykeyradar;

/** 解锁链路阶段记录的去重、乱序、超时与脱敏格式回归。 */
public final class UnlockTraceTest {
    public static void main(String[] args) {
        stageDeltasAndDeduplication();
        outOfOrderAndTimeoutIgnored();
        resetAndCompact();
        System.out.println("UnlockTraceTest passed");
    }

    private static void stageDeltasAndDeduplication() {
        UnlockTrace trace = new UnlockTrace();
        long base = 1_000_000_000L;
        trace.begin(base, "SYSTEM", "aa:bb");
        check(trace.mark(UnlockTrace.Stage.ADV_SYSTEM, base, "rssi=-61"), "首阶段应记录");
        check(trace.mark(UnlockTrace.Stage.WAKE_REQUEST, base + 120_000_000L, "attempt=1"),
                "唤醒阶段应记录");
        check(!trace.mark(UnlockTrace.Stage.WAKE_REQUEST, base + 200_000_000L, "duplicate"),
                "同一阶段只保留第一次");
        String diagnostic = trace.diagnostic();
        check(diagnostic.contains("SYS_ADV@0ms(+0ms)"), "首阶段应从起点算 0ms");
        check(diagnostic.contains("WAKE@120ms(+120ms)"), "第二阶段应显示总耗时与增量");
        check(diagnostic.contains("total_ms=120"), "总耗时应来自最后有效阶段");
        check(trace.markCount() == 2, "重复阶段不得增加计数");
    }

    private static void outOfOrderAndTimeoutIgnored() {
        UnlockTrace trace = new UnlockTrace();
        long base = 5_000_000_000L;
        trace.begin(base, "CALLBACK", "id");
        trace.mark(UnlockTrace.Stage.ADV_CALLBACK, base, "");
        trace.mark(UnlockTrace.Stage.GATT_CONNECTED, base + 500_000_000L, "");
        check(!trace.mark(UnlockTrace.Stage.GATT_CONNECT, base + 100_000_000L, ""),
                "乱序阶段不得生成负耗时");
        check(!trace.mark(UnlockTrace.Stage.AUTH_CMD5,
                        base + UnlockTrace.SESSION_TIMEOUT_MS * 1_000_000L + 1L, ""),
                "超时后的迟到回调不得混入旧链路");
    }

    private static void resetAndCompact() {
        UnlockTrace trace = new UnlockTrace();
        long base = 9_000_000_000L;
        trace.begin(base, "CALLBACK", "id");
        trace.mark(UnlockTrace.Stage.ADV_CALLBACK, base, "");
        trace.mark(UnlockTrace.Stage.WAKE_REQUEST, base + 50_000_000L, "");
        String compact = trace.compact();
        check(compact.contains("ADV 0ms") && compact.contains("WAKE 50ms"),
                "短格式应保留阶段和相对时间");
        trace.reset();
        check("inactive".equals(trace.diagnostic()), "重置后不得残留旧会话");
        check(trace.mark(UnlockTrace.Stage.WAKE_REQUEST, base + 60_000_000L, "") == false,
                "重置后必须重新 begin");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
