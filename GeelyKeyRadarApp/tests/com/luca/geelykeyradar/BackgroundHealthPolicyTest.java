package com.luca.geelykeyradar;

/** 后台冻结告警的误报边界与用户主动停止排除回归。 */
public final class BackgroundHealthPolicyTest {
    public static void main(String[] args) {
        userStopAndDisabledNeverAlert();
        shortGapAndNoCallbacksAloneNeverAlert();
        longGapDuringActiveScanAlertsFreeze();
        officialConnectedAndBluetoothOffAreNotFreeze();
        processFreezerAlertsButUserExitDoesNot();
        System.out.println("BackgroundHealthPolicyTest passed");
    }

    private static BackgroundHealthPolicy.Input activeScan() {
        BackgroundHealthPolicy.Input input = new BackgroundHealthPolicy.Input();
        input.serviceEnabled = true;
        input.bluetoothOn = true;
        input.scanning = true;
        input.scanUptimeMs = 10 * 60_000L;
        input.tickGapMs = 0L;
        input.bleCallbackAgeMs = 2_000L;
        return input;
    }

    private static void userStopAndDisabledNeverAlert() {
        BackgroundHealthPolicy.Input input = activeScan();
        input.tickGapMs = 5 * 60_000L;
        input.bleCallbackAgeMs = 5 * 60_000L;
        input.userStopped = true;
        check(!BackgroundHealthPolicy.evaluate(input).isAnomaly(), "用户主动停止不得告警");
        input.userStopped = false;
        input.serviceEnabled = false;
        check(!BackgroundHealthPolicy.evaluate(input).isAnomaly(), "总开关关闭不得告警");
    }

    private static void shortGapAndNoCallbacksAloneNeverAlert() {
        BackgroundHealthPolicy.Input input = activeScan();
        input.tickGapMs = BackgroundHealthPolicy.FREEZE_GAP_MS - 1L;
        input.bleCallbackAgeMs = input.tickGapMs;
        check(!BackgroundHealthPolicy.evaluate(input).isAnomaly(), "两分钟内调度抖动不得告警");
        input.tickGapMs = 0L;
        input.bleCallbackAgeMs = 2 * 60 * 60_000L;
        check(!BackgroundHealthPolicy.evaluate(input).isAnomaly(),
                "附近长期没有 BLE 设备时，单凭回调年龄不得判成冻结");
    }

    private static void longGapDuringActiveScanAlertsFreeze() {
        BackgroundHealthPolicy.Input input = activeScan();
        input.tickGapMs = 4 * 60_000L + 58_000L;
        input.bleCallbackAgeMs = 25 * 60_000L;
        BackgroundHealthPolicy.Snapshot result = BackgroundHealthPolicy.evaluate(input);
        check(result.isAnomaly() && result.kind == BackgroundHealthPolicy.Kind.TICK_GAP_FREEZE,
                "活跃扫描期间分钟级心跳空档应识别为冻结");
        check(result.title.contains("服务异常") && result.detail.contains("4 分 58 秒"),
                "首页原因必须包含实际停滞时长");
    }

    private static void officialConnectedAndBluetoothOffAreNotFreeze() {
        BackgroundHealthPolicy.Input input = activeScan();
        input.tickGapMs = 10 * 60_000L;
        input.bleCallbackAgeMs = 10 * 60_000L;
        input.officialConnected = true;
        check(!BackgroundHealthPolicy.evaluate(input).isAnomaly(), "官方连接态由 GATT 接管，不算后台冻结");
        input.officialConnected = false;
        input.bluetoothOn = false;
        check(!BackgroundHealthPolicy.evaluate(input).isAnomaly(), "蓝牙关闭是明确状态，不伪装成冻结");
    }

    private static void processFreezerAlertsButUserExitDoesNot() {
        BackgroundHealthPolicy.Input input = activeScan();
        input.previousSystemFreeze = true;
        input.previousSystemFreezeAtWallMs = 1_000_000L;
        input.nowWallMs = 2_000_000L;
        input.previousExitStage = "GATT_CONNECTED";
        input.previousExitStageAgeMs = 125_000L;
        input.previousExitDescription = "[freezer] test";
        BackgroundHealthPolicy.Snapshot freeze = BackgroundHealthPolicy.evaluate(input);
        check(freeze.isAnomaly() && freeze.kind == BackgroundHealthPolicy.Kind.PROCESS_FREEZER,
                "最近的 REASON_FREEZER 应出现在首页");
        check(freeze.detail.contains("GATT_CONNECTED") && freeze.detail.contains("2 分 5 秒"),
                "冻结详情应带死亡前阶段与年龄");
        check(freeze.detail.contains("[freezer] test"), "冻结详情应保留系统说明");
        check(BackgroundHealthPolicy.isSystemFreezer(14), "Android 14 对应 REASON_FREEZER");
        check(BackgroundHealthPolicy.isUserInitiatedExit(10)
                        && BackgroundHealthPolicy.isUserInitiatedExit(11),
                "用户划掉或停止应用必须被排除");
        input.previousSystemFreezeAtWallMs = 0L;
        input.nowWallMs = 25L * 60L * 60L * 1000L;
        check(!BackgroundHealthPolicy.evaluate(input).isAnomaly(),
                "冻结历史时间未知时也不把无限期旧记录带进首页");
        input.previousSystemFreeze = false;
        input.scanning = false;
        input.tickGapMs = 10 * 60_000L;
        input.bleCallbackAgeMs = 10 * 60_000L;
        input.scanUptimeMs = 10 * 60_000L;
        check(BackgroundHealthPolicy.evaluate(input).isAnomaly(),
                "冻结恢复后的首个tick即使扫描状态已回false，双停滞证据仍应保留告警");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
