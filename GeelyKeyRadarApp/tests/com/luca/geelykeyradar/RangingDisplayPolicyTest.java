package com.luca.geelykeyradar;

/** Android 16 测距结果展示的数值、置信度、过期与不可用边界。 */
public final class RangingDisplayPolicyTest {
    public static void main(String[] args) {
        validDistanceFormatsAndMapsToBar();
        staleAndInvalidValuesDoNotPretendToBeLive();
        unavailableAndIdleHaveClearText();
        labelsStayStable();
        vivoIsBlockedButOtherDevicesRemainAvailable();
        stopSettleFailureAndAddressCooldownsPreventRapidRestart();
        System.out.println("RangingDisplayPolicyTest passed");
    }

    private static RangingDisplayPolicy.Input valid() {
        RangingDisplayPolicy.Input input = new RangingDisplayPolicy.Input();
        input.active = true;
        input.distanceMeters = 2.4;
        input.rssi = -61;
        input.confidence = 2;
        input.technology = "BLE RSSI";
        input.updatedAtMonoMs = 10_000L;
        input.nowMonoMs = 10_500L;
        return input;
    }

    private static void validDistanceFormatsAndMapsToBar() {
        RangingDisplayPolicy.Result result = RangingDisplayPolicy.evaluate(valid());
        check("2.4 m".equals(result.distanceText), "距离应保留一位小数");
        check(result.progress == 760, "2.4m 应映射为接近度 760，实际=" + result.progress);
        check(result.detail.contains("RSSI -61 dBm") && result.detail.contains("置信度 高"),
                "详情应包含 RSSI 与置信度");
        check(!result.stale, "500ms 内不是过期");
    }

    private static void staleAndInvalidValuesDoNotPretendToBeLive() {
        RangingDisplayPolicy.Input input = valid();
        input.nowMonoMs = input.updatedAtMonoMs + RangingDisplayPolicy.STALE_MS + 1L;
        RangingDisplayPolicy.Result stale = RangingDisplayPolicy.evaluate(input);
        check(stale.stale && stale.detail.contains("已过期"), "超过3秒必须标记过期");
        input = valid();
        input.distanceMeters = Double.NaN;
        input.rssi = Integer.MIN_VALUE;
        RangingDisplayPolicy.Result invalid = RangingDisplayPolicy.evaluate(input);
        check("--".equals(invalid.distanceText), "无距离必须显示 --");
        check(invalid.progress == 0, "无距离不得画成很近");
        check(invalid.detail.contains("RSSI --"), "无 RSSI 不得伪造数值");
    }

    private static void unavailableAndIdleHaveClearText() {
        RangingDisplayPolicy.Input input = new RangingDisplayPolicy.Input();
        input.available = false;
        input.status = "本机没有 RANGING_SERVICE";
        RangingDisplayPolicy.Result unavailable = RangingDisplayPolicy.evaluate(input);
        check(unavailable.detail.contains("没有 RANGING_SERVICE"), "不可用应显示具体原因");
        input = new RangingDisplayPolicy.Input();
        input.status = "尚未开始";
        check(RangingDisplayPolicy.evaluate(input).detail.contains("尚未开始"),
                "未开始应显示明确状态");
    }

    private static void labelsStayStable() {
        check("BLE RSSI".equals(RangingDisplayPolicy.technologyLabel(3)), "BLE RSSI 标签");
        check("BLE CS".equals(RangingDisplayPolicy.technologyLabel(1)), "BLE CS 标签");
        check("高".equals(RangingDisplayPolicy.confidenceLabel(2)), "高置信度");
        check("未知".equals(RangingDisplayPolicy.confidenceLabel(99)), "未知置信度不得崩溃");
    }

    private static void vivoIsBlockedButOtherDevicesRemainAvailable() {
        check(RangingDisplayPolicy.isOemBlocked("vivo", "vivo", "V2426A"),
                "vivo 必须禁用系统测距");
        check(RangingDisplayPolicy.isOemBlocked("iQOO", "vivo", "PD2426"),
                "iQOO/OriginOS 也必须禁用系统测距");
        check(!RangingDisplayPolicy.isOemBlocked("Google", "google", "Pixel 9"),
                "非 vivo 设备不能被误封");
        check(RangingDisplayPolicy.platformBlockedReason("vivo", "vivo", "V2426A").contains("重启风险"),
                "禁用原因应明确提示系统重启风险");
    }

    private static void stopSettleFailureAndAddressCooldownsPreventRapidRestart() {
        RangingDisplayPolicy.SessionGate gate = new RangingDisplayPolicy.SessionGate();
        String address = "AA:BB:CC:DD:EE:FF";
        check(RangingDisplayPolicy.canStart(gate, address, 10_000L),
                "首次启动应允许");
        gate.recordStart(address, 10_000L);
        check(!RangingDisplayPolicy.canStart(gate, address.toLowerCase(),
                10_000L + RangingDisplayPolicy.SAME_ADDRESS_COOLDOWN_MS - 1L),
                "同一地址冷却期内不得重复注册");
        check(RangingDisplayPolicy.canStart(gate, address,
                10_000L + RangingDisplayPolicy.SAME_ADDRESS_COOLDOWN_MS),
                "同地址冷却结束后应允许");
        gate.recordStop(200_000L);
        check(!RangingDisplayPolicy.canStart(gate, address, 200_500L),
                "停止后必须等待系统清理");
        check(RangingDisplayPolicy.canStart(gate, address,
                200_000L + RangingDisplayPolicy.STOP_SETTLE_MS),
                "停止清理窗口结束后应允许新地址");
        gate.recordFailure(300_000L);
        check(!RangingDisplayPolicy.canStart(gate, "11:22:33:44:55:66", 300_100L),
                "启动失败后必须全局冷却");
        check(RangingDisplayPolicy.startBlockedReason(gate, address, 300_100L)
                        .contains("冷却"),
                "失败冷却应给用户明确原因");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
