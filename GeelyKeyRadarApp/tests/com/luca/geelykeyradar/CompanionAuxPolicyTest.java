package com.luca.geelykeyradar;

/** 伴生设备/系统代扫辅助边界的纯 Java 回归。 */
public final class CompanionAuxPolicyTest {
    public static void main(String[] args) {
        systemScanRequiresRunningService();
        associationRequiresAndroid12AndFeature();
        presenceIsWakeOnly();
        android16UsesAssociationId();
        auxAllowsPreConnectRaceAndGuardsConnectedStream();
        auxRefreshTracksModePlanAndStaleTimeout();
        systemAuxAlwaysUsesAggressiveMatchMode();
        System.out.println("CompanionAuxPolicyTest passed");
    }

    private static void systemScanRequiresRunningService() {
        check(CompanionAuxPolicy.shouldStartSystemScan(true, true, true, false),
                "正常状态应启动系统代扫");
        check(!CompanionAuxPolicy.shouldStartSystemScan(false, true, true, false),
                "服务关闭不得启动");
        check(!CompanionAuxPolicy.shouldStartSystemScan(true, false, true, false),
                "蓝牙关闭不得启动");
        check(!CompanionAuxPolicy.shouldStartSystemScan(true, true, false, false),
                "缺权限不得启动");
        check(!CompanionAuxPolicy.shouldStartSystemScan(true, true, true, true),
                "兼容抓包期间不得混入系统代扫");
    }

    private static void associationRequiresAndroid12AndFeature() {
        check(!CompanionAuxPolicy.canAssociate(30, true), "Android 11 不支持 CDM");
        check(!CompanionAuxPolicy.canAssociate(31, false), "系统无 CDM 功能时不能关联");
        check(CompanionAuxPolicy.canAssociate(31, true), "Android 12+ 且支持 CDM 才能关联");
    }

    private static void android16UsesAssociationId() {
        check(!CompanionAuxPolicy.usesAssociationIdObservation(35, 7),
                "Android 15 仍应使用地址接口");
        check(CompanionAuxPolicy.usesAssociationIdObservation(36, 7),
                "Android 16 有 associationId 时应使用新接口");
        check(!CompanionAuxPolicy.usesAssociationIdObservation(36, -1),
                "没有 associationId 时必须回退旧接口");
    }

    private static void presenceIsWakeOnly() {
        check(CompanionAuxPolicy.shouldObservePresence(31, true, true),
                "已关联且服务开启时应观察出现事件");
        check(!CompanionAuxPolicy.shouldObservePresence(31, false, true),
                "未关联不得观察");
        check(CompanionAuxPolicy.isPresenceWakeOnly(true),
                "出现事件只用于唤醒，不直接车控");
    }

    private static void auxAllowsPreConnectRaceAndGuardsConnectedStream() {
        check(CompanionAuxPolicy.shouldProcessAuxResults(false, false, true, 9_500L, 10_000L, 3_000L),
                "未连接接近阶段必须允许 LOW_LATENCY 的系统代扫第一时间介入，避免被降级到 LOW_POWER 的主扫描压制");
        check(!CompanionAuxPolicy.shouldProcessAuxResults(true, false, true, 9_000L, 10_000L, 3_000L),
                "已连接且主ScanCallback 3秒内活跃时，系统代扫不得抢占观察槽位");
        check(!CompanionAuxPolicy.shouldProcessAuxResults(false, true, true, 9_000L, 10_000L, 3_000L),
                "GATT已连接且主ScanCallback 3秒内活跃时，系统代扫不得抢占观察槽位");
        check(CompanionAuxPolicy.shouldProcessAuxResults(true, false, true, 6_000L, 10_000L, 3_000L),
                "主ScanCallback 超过3秒无回调时，系统代扫应接管处理");
        check(CompanionAuxPolicy.shouldProcessAuxResults(true, false, false, 9_500L, 10_000L, 3_000L),
                "主ScanCallback 未运行时，系统代扫应接管处理");
    }

    private static void auxRefreshTracksModePlanAndStaleTimeout() {
        long start = 100_000L;
        check(!CompanionAuxPolicy.shouldRefreshAuxScan(
                        true, "planA", "planA", 2, 2, false, false, start + 60_000L, start, 0L),
                "计划与模式一致且未超25分钟时不得无故重启系统代扫");
        check(CompanionAuxPolicy.shouldRefreshAuxScan(
                        true, "planA", "planA", 1, 2, false, false, start + 60_000L, start, 0L),
                "BALANCED 切回 LOW_LATENCY 时即使系统代扫仍在运行也必须同步刷新");
        check(CompanionAuxPolicy.shouldRefreshAuxScan(
                        true, "planA", "planB", 2, 2, false, false, start + 60_000L, start, 0L),
                "过滤计划变化时必须同步刷新系统代扫");
        check(CompanionAuxPolicy.shouldRefreshAuxScan(
                        true, "planA", "planA", 2, 2, false, false,
                        start + CompanionAuxPolicy.MAX_STALE_AUX_SCAN_MS, start, 0L),
                "连续运行满 25 分钟无回调应刷新系统代扫，避开系统 30 分钟长扫描降级");
        check(!CompanionAuxPolicy.shouldRefreshAuxScan(
                        true, "planA", "planA", 2, 2, false, false,
                        start + CompanionAuxPolicy.MAX_STALE_AUX_SCAN_MS, start,
                        start + CompanionAuxPolicy.MAX_STALE_AUX_SCAN_MS - 10_000L),
                "1 分钟内刚收到过系统代扫回调时不得无故打断");
        check(CompanionAuxPolicy.shouldRefreshAuxScan(
                        true, "planA", "planA", 2, 2, false, true,
                        start + CompanionAuxPolicy.INTERACTIVE_AUX_REFRESH_AGE_MS, start, 0L),
                "亮屏硬恢复且系统代扫已启动满10分钟无回调时应一并刷新");
    }

    private static void systemAuxAlwaysUsesAggressiveMatchMode() {
        check(CompanionAuxPolicy.forceAggressiveSystemAuxMatchMode(),
                "系统代扫必须固定使用 AGGRESSIVE，避免与主扫描一起被 STICKY 扣留首包");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
