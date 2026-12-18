package com.luca.geelykeyradar;

import java.util.Arrays;
import java.util.Collections;

/** 验证 Wi-Fi 双通道省电状态机的稳定期、缺失宽限、车辆打断与交互恢复窗口。 */
public final class WifiPauseStateTest {

    /** 运行全部 WifiPauseState 单元测试。 */
    public static void main(String[] args) {
        connectedChannelLifecycleAndGrace();
        nearbyChannelLifecycleAndVehicleGuard();
        connectedPrecedenceAndInteractiveWindow();
        disableAndTaskBlockClearsPause();
        System.out.println("WifiPauseStateTest passed");
    }

    /** 验证已连接通道：20 秒稳定后进入暂停、短暂读取失败保持暂停、超时退出。 */
    private static void connectedChannelLifecycleAndGrace() {
        WifiPauseState state = new WifiPauseState();
        state.configure(true, Arrays.asList("HomeWiFi"), false, Collections.emptyList(), Collections.emptyList());

        state.onConnectedSsidRead(WifiSsidStatus.OK, "\"HomeWiFi\"", 1_000L);
        WifiPauseState.EvalResult r1 = state.evaluate(true, true, false, false, false, false, false, 0L, 20_999L);
        check(!r1.paused && !r1.changed, "未满 20 秒稳定期不得提前暂停");

        WifiPauseState.EvalResult r2 = state.evaluate(true, true, false, false, false, false, false, 0L, 21_000L);
        check(r2.paused && r2.changed && r2.byConnected && !r2.byNearby, "满 20 秒且无车辆活动应进入已连接省电");
        check("CONNECTED".equals(state.pauseStatus()), "正常连接时细分状态应为 CONNECTED");
        check(state.desiredScanMode(21_000L) == WifiPauseState.ScanMode.BALANCED, "已连接省电默认用 BALANCED");
        check(state.notificationSummary().contains("Wi-Fi 驻留省电"), "正常驻留文案应准确");

        // 偶发 <unknown ssid> 不应立刻退暂停，宽限期 2 分钟内保持暂停并提示不可读
        state.onConnectedSsidRead(WifiSsidStatus.UNKNOWN_SSID, "", 30_000L);
        WifiPauseState.EvalResult transientHold = state.evaluate(true, true, false, false, false, false, false, 0L, 30_000L);
        check(transientHold.paused && "CONNECTED_UNREADABLE".equals(state.pauseStatus()), "脱敏失败宽限期内应保持暂停");
        check(state.notificationSummary().contains("暂不可读"), "不可读宽限文案应提示保持低频扫描");

        // 超过 2 分钟仍读不到名称则真正退暂停
        state.onConnectedSsidRead(WifiSsidStatus.UNKNOWN_SSID, "", 150_000L);
        WifiPauseState.EvalResult dropped = state.evaluate(true, true, false, false, false, false, false, 0L, 150_000L);
        check(!dropped.paused && dropped.changed && "NONE".equals(state.pauseStatus()), "超过 2 分钟读失败应退暂停恢复全速");

        // 重新连上后验证明确未连接宽限（20 秒）
        state.onConnectedSsidRead(WifiSsidStatus.OK, "HomeWiFi", 200_000L);
        state.evaluate(true, true, false, false, false, false, false, 0L, 220_000L);
        check(state.isPaused(), "重新稳定后应再次进入暂停");
        state.onConnectedSsidRead(WifiSsidStatus.NOT_CONNECTED, "", 225_000L);
        state.evaluate(true, true, false, false, false, false, false, 0L, 225_000L);
        check(state.isPaused() && "CONNECTED_DISCONNECTED".equals(state.pauseStatus()), "未连接 20 秒宽限期内应提示即将恢复");
        check(state.notificationSummary().contains("已断开"), "断连宽限文案应明确说明已断开");

        state.onConnectedSsidRead(WifiSsidStatus.NOT_CONNECTED, "", 245_000L);
        state.evaluate(true, true, false, false, false, false, false, 0L, 245_000L);
        check(!state.isPaused(), "超过 20 秒断连宽限应恢复全速扫描");
    }

    /** 验证附近通道：60 秒连续命中、90 秒车辆安静门限、车辆靠近立即打断。 */
    private static void nearbyChannelLifecycleAndVehicleGuard() {
        WifiPauseState state = new WifiPauseState();
        state.configure(false, Collections.emptyList(), true,
                Arrays.asList("OfficeAP"), Arrays.asList("aa:bb:cc:dd:ee:ff"));

        WifiNearbyPresence.Observation strongMatch =
                new WifiNearbyPresence.Observation("OfficeAP", "AA:BB:CC:DD:EE:FF", -70);
        WifiNearbyPresence.Match m = state.onNearbyScanResult(true, Arrays.asList(strongMatch), 10_000L);
        check(m.matched && m.strongestRssi == -70, "命中指定 SSID 与 BSSID 应返回最强信号");

        // 车辆刚发过广播（10 秒前）不得进入附近暂停
        WifiPauseState.EvalResult nearCar = state.evaluate(true, true, false, false, false, false, false, 70_000L, 75_000L);
        check(!nearCar.paused, "90 秒内见过本车不得进入附近 Wi-Fi 暂停");

        // 车辆安静超过 90 秒且连续命中超过 60 秒 -> 进入附近暂停
        WifiPauseState.EvalResult quiet = state.evaluate(true, true, false, false, false, false, false, 10_000L, 105_000L);
        check(quiet.paused && quiet.byNearby && !quiet.byConnected, "车辆安静且连续命中满 60 秒应进入附近暂停");
        check("NEARBY".equals(state.pauseStatus()), "附近命中状态应为 NEARBY");
        check(state.desiredScanMode(105_000L) == WifiPauseState.ScanMode.LOW_POWER, "附近省电应使用更省电的 LOW_POWER");

        // 后续一次未扫到进入 180 秒丢失宽限
        state.onNearbyScanResult(true, Collections.emptyList(), 135_000L);
        state.evaluate(true, true, false, false, false, false, false, 10_000L, 135_000L);
        check(state.isPaused() && "NEARBY_LOST".equals(state.pauseStatus()), "丢失宽限期内应标记 NEARBY_LOST");
        check(state.notificationSummary().contains("信号已消失"), "丢失宽限文案应提示信号已消失");

        // 发现官方连接或待发车控时立刻退出暂停
        WifiPauseState.EvalResult busy = state.evaluate(true, true, false, true, false, false, false, 10_000L, 140_000L);
        check(!busy.paused && busy.changed, "官方钥匙连上时必须立即退出暂停");
    }

    /** 验证双通道同时命中时已连接优先，且亮屏 20 秒交互窗口临时切 LOW_LATENCY。 */
    private static void connectedPrecedenceAndInteractiveWindow() {
        WifiPauseState state = new WifiPauseState();
        state.configure(true, Arrays.asList("Home"), true, Arrays.asList("Office"), Collections.emptyList());

        state.onConnectedSsidRead(WifiSsidStatus.OK, "Home", 1_000L);
        state.onNearbyScanResult(true, Arrays.asList(new WifiNearbyPresence.Observation("Office", "11:22:33:44:55:66", -65)), 1_000L);
        WifiPauseState.EvalResult both = state.evaluate(true, true, false, false, false, false, false, 0L, 70_000L);
        check(both.paused && both.byConnected && !both.byNearby, "已连接通道命中时应优先归因已连接");

        state.markInteractiveResume(70_000L);
        check(state.desiredScanMode(70_000L) == WifiPauseState.ScanMode.LOW_LATENCY, "刚亮屏应临时切 LOW_LATENCY");
        check(state.desiredScanMode(89_999L) == WifiPauseState.ScanMode.LOW_LATENCY, "20 秒内应保持 LOW_LATENCY");
        check(state.desiredScanMode(90_000L) == WifiPauseState.ScanMode.BALANCED, "超过 20 秒应回落 BALANCED");
    }

    /** 验证任务阻塞（兼容抓包/广播探针）或关闭总开关时立即清停。 */
    private static void disableAndTaskBlockClearsPause() {
        WifiPauseState state = new WifiPauseState();
        state.configure(true, Arrays.asList("Home"), false, Collections.emptyList(), Collections.emptyList());
        state.onConnectedSsidRead(WifiSsidStatus.OK, "Home", 1_000L);
        state.evaluate(true, true, false, false, false, false, false, 0L, 25_000L);
        check(state.isPaused(), "应已进入暂停");

        WifiPauseState.EvalResult taskBlocked = state.evaluate(true, true, true, false, false, false, false, 0L, 26_000L);
        check(!taskBlocked.paused && taskBlocked.changed, "兼容抓包或广播探针期间不得暂停扫描");

        state.evaluate(true, true, false, false, false, false, false, 0L, 27_000L);
        check(state.isPaused(), "任务结束后应恢复省电判定");

        state.clearRuntimeOnDisable();
        check(!state.isPaused() && "NONE".equals(state.pauseStatus()), "关闭总开关必须清空暂停态");
    }

    /** 断言失败时抛出带语义说明的错误。 */
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
