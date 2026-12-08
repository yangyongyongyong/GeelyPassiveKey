package com.luca.geelykeyradar;

/** 蓝牙控制器能力到扫描/PHY 实验建议的映射回归。 */
public final class BluetoothCapabilityPolicyTest {
    public static void main(String[] args) {
        capabilitiesAreReportedWithoutOverclaiming();
        crowdedOnlySuggestsStickyWhenHardwareFilterExists();
        matchModeIsExplicit();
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

    private static void crowdedOnlySuggestsStickyWhenHardwareFilterExists() {
        BluetoothCapabilityPolicy.Input input = new BluetoothCapabilityPolicy.Input();
        input.crowdedEnvironment = true;
        input.offloadedFilteringSupported = true;
        check(BluetoothCapabilityPolicy.MATCH_STICKY.equals(
                BluetoothCapabilityPolicy.evaluate(input).recommendedMatchMode),
                "有硬件过滤且车多时才建议STICKY A/B");
        input.offloadedFilteringSupported = false;
        check(BluetoothCapabilityPolicy.MATCH_AGGRESSIVE.equals(
                BluetoothCapabilityPolicy.evaluate(input).recommendedMatchMode),
                "无硬件过滤时不应只靠STICKY");
        input.crowdedEnvironment = false;
        input.offloadedFilteringSupported = true;
        check(BluetoothCapabilityPolicy.MATCH_AGGRESSIVE.equals(
                BluetoothCapabilityPolicy.evaluate(input).recommendedMatchMode),
                "非车多场景保持AGGRESSIVE");
    }

    private static void matchModeIsExplicit() {
        check("STICKY".equals(BluetoothCapabilityPolicy.matchMode(true)), "稳定模式=STICKY");
        check("AGGRESSIVE".equals(BluetoothCapabilityPolicy.matchMode(false)), "默认=AGGRESSIVE");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
