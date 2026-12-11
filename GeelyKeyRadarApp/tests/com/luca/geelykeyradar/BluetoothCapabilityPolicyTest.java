package com.luca.geelykeyradar;

/** 蓝牙控制器能力到扫描/PHY 实验建议的映射回归。 */
public final class BluetoothCapabilityPolicyTest {
    public static void main(String[] args) {
        capabilitiesAreReportedWithoutOverclaiming();
        alwaysKeepsAggressiveMatchModeEvenInCrowdedOrSlowEnvironments();
        System.out.println("BluetoothCapabilityPolicyTest passed");
    }

    private static void capabilitiesAreReportedWithoutOverclaiming() {
        BluetoothCapabilityPolicy.Input input = new BluetoothCapabilityPolicy.Input();
        input.le2mPhySupported = true;
        input.leCodedPhySupported = true;
        input.offloadedFilteringSupported = true;
        BluetoothCapabilityPolicy.Result result = BluetoothCapabilityPolicy.evaluate(input);
        check(result.capabilityLine.contains("2M=支持"), "应报告2M能力");
        check(result.capabilityLine.contains("Coded=支持"), "应报告Coded能力");
        check(result.advice.contains("默认不要开启"), "Coded PHY必须明确不建议默认开启");
        check(result.supports2mPhy(), "2M能力应可供GATT实验使用");
    }

    private static void alwaysKeepsAggressiveMatchModeEvenInCrowdedOrSlowEnvironments() {
        BluetoothCapabilityPolicy.Input input = new BluetoothCapabilityPolicy.Input();
        input.crowdedEnvironment = true;
        input.offloadedFilteringSupported = true;
        input.advertisingMedianMs = 1875L;
        BluetoothCapabilityPolicy.Result result = BluetoothCapabilityPolicy.evaluate(input);
        check(BluetoothCapabilityPolicy.MATCH_AGGRESSIVE.equals(result.recommendedMatchMode),
                "车多或慢广播场景均必须保持 AGGRESSIVE，避免 STICKY 扣留首包");
        check(BluetoothCapabilityPolicy.MATCH_AGGRESSIVE.equals(BluetoothCapabilityPolicy.matchMode(true)),
                "即使传入历史开关也必须固定返回 AGGRESSIVE");
        check(BluetoothCapabilityPolicy.MATCH_AGGRESSIVE.equals(BluetoothCapabilityPolicy.matchMode(false)),
                "默认匹配模式必须为 AGGRESSIVE");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
