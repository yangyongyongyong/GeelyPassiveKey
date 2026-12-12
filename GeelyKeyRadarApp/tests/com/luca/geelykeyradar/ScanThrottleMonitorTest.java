package com.luca.geelykeyradar;

/** 最近 3 分钟蓝牙扫描频率与手机降频判定的纯 Java 回归。 */
public final class ScanThrottleMonitorTest {
    public static void main(String[] args) {
        detectsPrimaryThrottledWhenAuxLeadsOrPrimaryRunsLowPower();
        distinguishesSlowCarWhenBothPathsSlow();
        reportsSystemLimitsHonestly();
        doesNotGuessThrottleWhenAwayWithNoSignal();
        System.out.println("ScanThrottleMonitorTest passed");
    }

    private static BackgroundRestrictionPolicy.Input healthySystem() {
        BackgroundRestrictionPolicy.Input in = new BackgroundRestrictionPolicy.Input();
        in.batteryWhitelisted = true;
        in.appStandbyBucket = BackgroundRestrictionPolicy.BUCKET_EXEMPTED;
        return in;
    }

    private static void detectsPrimaryThrottledWhenAuxLeadsOrPrimaryRunsLowPower() {
        ScanThrottleMonitor monitor = new ScanThrottleMonitor();
        long base = 1_000_000L;
        // PI 系统代扫在 1.5s 左右连续收包，主扫描 CB 只有 5 秒一次（模拟 vivo LOW_POWER 降级）
        for (int i = 0; i < 6; i++) {
            long t = base + i * 1_600L;
            monitor.recordAuxPacket(t * 1_000_000L, t);
        }
        monitor.recordPrimaryPacket(base * 1_000_000L, base);
        monitor.recordPrimaryPacket((base + 5_100L) * 1_000_000L, base + 5_100L);

        ScanThrottleMonitor.Result res = monitor.evaluate(base + 8_500L, "LOW_LATENCY", healthySystem());
        check(res.level == ScanThrottleMonitor.Level.PRIMARY_THROTTLED,
                "PI 连续收包而 CB 出现 5s 间隔/漏包时，必须识别为手机疑似降低主扫描频率");
        check(res.isWarning(), "降频状态必须为告警态");
        check(res.summary.contains("主扫仅 2 包") && res.summary.contains("PI 系统代扫收到 6 包"),
                "界面文案应直观显示 3 分钟双路收包对比");
    }

    private static void distinguishesSlowCarWhenBothPathsSlow() {
        ScanThrottleMonitor monitor = new ScanThrottleMonitor();
        long base = 2_000_000L;
        for (int i = 0; i < 4; i++) {
            long t = base + i * 4_000L;
            monitor.recordPrimaryPacket(t * 1_000_000L, t);
            monitor.recordAuxPacket(t * 1_000_000L, t);
        }
        ScanThrottleMonitor.Result res = monitor.evaluate(base + 13_000L, "LOW_LATENCY", healthySystem());
        check(res.level == ScanThrottleMonitor.Level.BOTH_SLOW,
                "双路间隔同步达 4 秒时应判定偏像车机慢播而非手机单方面降频");
    }

    private static void reportsSystemLimitsHonestly() {
        ScanThrottleMonitor monitor = new ScanThrottleMonitor();
        BackgroundRestrictionPolicy.Input sys = healthySystem();
        sys.powerSaveMode = true;
        ScanThrottleMonitor.Result res = monitor.evaluate(100_000L, "LOW_LATENCY", sys);
        check(res.level == ScanThrottleMonitor.Level.SYSTEM_LIMITED,
                "系统省电模式开启时必须提示存在限制");
        check(res.summary.contains("系统省电模式已开"), "应明确列出限制原因");
    }

    private static void doesNotGuessThrottleWhenAwayWithNoSignal() {
        ScanThrottleMonitor monitor = new ScanThrottleMonitor();
        long base = 3_000_000L;
        monitor.recordWatchdogRestart(base);
        // 超过 3 分钟窗口的旧包应被滑窗淘汰
        monitor.recordPrimaryPacket(10_000L * 1_000_000L, 10_000L);
        ScanThrottleMonitor.Result res = monitor.evaluate(base + 5_000L, "LOW_LATENCY", healthySystem());
        check(res.level == ScanThrottleMonitor.Level.NO_VEHICLE_SIGNAL,
                "3 分钟内无本车信号时应进入无信号状态，不得误报降频");
        check(res.cbCount == 0 && res.restarts3m == 1, "旧样本应滑出窗口，3 分钟重启计数应准确");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
