package com.luca.geelykeyradar;

/** 地址轮换放宽、扫描退避与提示门槛回归。 */
public final class AddressRotationPolicyTest {
    public static void main(String[] args) {
        detectsRotation();
        rotatedHintNeedsStableEvidence();
        scanBackoffGrowsWithFailures();
        hintRequiresRepeatedEvidence();
        System.out.println("AddressRotationPolicyTest passed");
    }

    private static void detectsRotation() {
        check(AddressRotationPolicy.isRotatedFrom("22:BF:D8:2C:7E:0D", "EE:52:13:CB:7B:08"),
                "不同有效地址应识别为轮换");
        check(!AddressRotationPolicy.isRotatedFrom("22:BF:D8:2C:7E:0D", "22:bf:d8:2c:7e:0d"),
                "大小写不同不是轮换");
        check(!AddressRotationPolicy.isRotatedFrom("", "EE:52:13:CB:7B:08"), "无已学地址不算轮换");
        check(!AddressRotationPolicy.isRotatedFrom("22:BF:D8:2C:7E:0D", ""), "无观测地址不算轮换");
    }

    private static void rotatedHintNeedsStableEvidence() {
        check(AddressRotationPolicy.allowsRotatedHint(-88, true, 3, 2000L),
                "轮换 + 稳定厂商线索 + 连续观测应放宽 RSSI 门槛");
        check(!AddressRotationPolicy.allowsRotatedHint(-88, false, 3, 2000L),
                "没有稳定厂商线索不得放宽");
        check(!AddressRotationPolicy.allowsRotatedHint(-88, true, 1, 2000L),
                "只看到一包不得放宽");
        check(!AddressRotationPolicy.allowsRotatedHint(-88, true, 3, 500L),
                "观察不足 1.5 秒不得放宽");
        check(!AddressRotationPolicy.allowsRotatedHint(-127, true, 3, 2000L), "无效 RSSI 不得放宽");
        check(!AddressRotationPolicy.allowsRotatedHint(0, true, 3, 2000L), "非法 RSSI 不得放宽");
    }

    private static void scanBackoffGrowsWithFailures() {
        check(AddressRotationPolicy.backoffMsFor(0, false) == 0L, "未失败不退避");
        check(AddressRotationPolicy.backoffMsFor(2, false) == 45_000L, "两次失败 45 秒");
        check(AddressRotationPolicy.backoffMsFor(4, false) == 90_000L, "四次失败 90 秒");
        check(AddressRotationPolicy.backoffMsFor(8, false) == 180_000L, "八次失败 180 秒");
        check(AddressRotationPolicy.backoffMsFor(6, true) == 30_000L, "亮屏强制恢复最多退避 30 秒");
    }

    private static void hintRequiresRepeatedEvidence() {
        check(AddressRotationPolicy.shouldShowRotationHint("22:BF:D8:2C:7E:0D",
                "EE:52:13:CB:7B:08", 3), "连续三次轮换线索应提示");
        check(!AddressRotationPolicy.shouldShowRotationHint("22:BF:D8:2C:7E:0D",
                "EE:52:13:CB:7B:08", 2), "一两次不足以提示");
        check(AddressRotationPolicy.rotationHint("a", "b").contains("重新识别"), "提示文案应可执行");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
