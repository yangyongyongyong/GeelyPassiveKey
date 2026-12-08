package com.luca.geelykeyradar;

/** ColorOS o-kill / 电池强停识别与用户主动强停的误报边界。 */
public final class OppoBackgroundPolicyTest {
    public static void main(String[] args) {
        vendorDetectionCoversColorOsFamily();
        classifiesOnlyVendorKills();
        guideMentionsRequiredColorOsSettings();
        System.out.println("OppoBackgroundPolicyTest passed");
    }

    private static void vendorDetectionCoversColorOsFamily() {
        check(OppoBackgroundPolicy.isOppoFamily("OPPO", "OPPO"), "OPPO");
        check(OppoBackgroundPolicy.isOppoFamily("OnePlus", "OnePlus"), "OnePlus");
        check(OppoBackgroundPolicy.isOppoFamily("realme", "realme"), "realme");
        check(!OppoBackgroundPolicy.isOppoFamily("vivo", "iQOO"), "vivo 不是 ColorOS");
        check(!OppoBackgroundPolicy.isOppoFamily("Google", "Pixel"), "Pixel 不是 ColorOS");
    }

    private static void classifiesOnlyVendorKills() {
        check(OppoBackgroundPolicy.classifyExit(13, "o-kill(40)")
                        == OppoBackgroundPolicy.ExitKind.O_KILL,
                "reason 13 + o-kill 应识别为厂商杀手");
        check(OppoBackgroundPolicy.classifyExit(10,
                        "stop com.luca.geelykeyradar due to from pid 4501 (com.oplus.battery)")
                        == OppoBackgroundPolicy.ExitKind.BATTERY_FORCE_STOP,
                "com.oplus.battery 强停即使 reason=USER_REQUESTED 也不能算用户操作");
        check(OppoBackgroundPolicy.classifyExit(10, "[FORCE STOP] user pressed stop")
                        == OppoBackgroundPolicy.ExitKind.NONE,
                "没有厂商说明的强停仍属用户操作");
        check(OppoBackgroundPolicy.classifyExit(14, "[freezer] process frozen")
                        == OppoBackgroundPolicy.ExitKind.NONE,
                "普通 freezer 不由 ColorOS 规则接管");
        check(OppoBackgroundPolicy.classifyExit(13, "")
                        == OppoBackgroundPolicy.ExitKind.NONE, "空说明不得猜测");
    }

    private static void guideMentionsRequiredColorOsSettings() {
        String steps = OppoBackgroundPolicy.guideSteps();
        check(steps.contains("自启动") && steps.contains("关联启动"), "必须包含自启动/关联启动");
        check(steps.contains("允许后台活动"), "必须包含允许后台活动");
        check(steps.contains("锁定"), "必须包含最近任务锁定");
        check(OppoBackgroundPolicy.title(OppoBackgroundPolicy.ExitKind.O_KILL).contains("o-kill"),
                "o-kill 标题应可辨认");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
