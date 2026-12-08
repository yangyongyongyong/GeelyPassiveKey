package com.luca.geelykeyradar;

/** 周期任务只在 ColorOS 系注册，且绝不覆盖用户关闭总开关。 */
public final class WatchdogPolicyTest {
    public static void main(String[] args) {
        check(WatchdogPolicy.shouldScheduleJob(true, true), "ColorOS 且服务开启时应注册 Job");
        check(!WatchdogPolicy.shouldScheduleJob(true, false), "用户关闭服务后不得注册 Job");
        check(!WatchdogPolicy.shouldScheduleJob(false, true), "其他机型不注册冗余 Job");
        check(WatchdogPolicy.shouldRestartService(true, false), "服务开启但未运行时应重启");
        check(!WatchdogPolicy.shouldRestartService(true, true), "服务已运行时不重复拉起");
        check(!WatchdogPolicy.shouldRestartService(false, false), "用户关闭后不得拉起");
        System.out.println("WatchdogPolicyTest passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
