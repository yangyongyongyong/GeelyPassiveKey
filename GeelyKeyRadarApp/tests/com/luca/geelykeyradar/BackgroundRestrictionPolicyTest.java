package com.luca.geelykeyradar;

/** 电池白名单之外的待机分组、后台限制与 Low Power Standby 判定。 */
public final class BackgroundRestrictionPolicyTest {
    public static void main(String[] args) {
        readyOnlyWhenAllSignalsClear();
        restrictedAndLowPowerStandbyNeedAction();
        rareAndDozeAreManual();
        bucketLabelsRemainStable();
        System.out.println("BackgroundRestrictionPolicyTest passed");
    }

    private static BackgroundRestrictionPolicy.Input ready() {
        BackgroundRestrictionPolicy.Input input = new BackgroundRestrictionPolicy.Input();
        input.batteryWhitelisted = true;
        input.appStandbyBucket = BackgroundRestrictionPolicy.BUCKET_WORKING_SET;
        input.lowPowerStandbyEnabled = true;
        input.lowPowerStandbyExempt = true;
        return input;
    }

    private static void readyOnlyWhenAllSignalsClear() {
        BackgroundRestrictionPolicy.Result result = BackgroundRestrictionPolicy.evaluate(ready());
        check(result.level == BackgroundRestrictionPolicy.Level.READY, "全部正常应为 READY");
        check(result.detail.contains("Low Power Standby：已启用 · 已豁免"), "应显示LPS豁免");
        check(result.shortLine.contains("工作集"), "短行应包含待机分组");
    }

    private static void restrictedAndLowPowerStandbyNeedAction() {
        BackgroundRestrictionPolicy.Input input = ready();
        input.backgroundRestricted = true;
        check(BackgroundRestrictionPolicy.evaluate(input).level
                == BackgroundRestrictionPolicy.Level.ACTION_REQUIRED, "系统后台限制必须提示处理");
        input = ready();
        input.lowPowerStandbyExempt = false;
        check(BackgroundRestrictionPolicy.evaluate(input).level
                == BackgroundRestrictionPolicy.Level.ACTION_REQUIRED, "LPS未豁免必须提示处理");
        input = ready();
        input.batteryWhitelisted = false;
        check(BackgroundRestrictionPolicy.evaluate(input).level
                == BackgroundRestrictionPolicy.Level.ACTION_REQUIRED, "无电池白名单必须提示处理");
        input = ready();
        input.appStandbyBucket = BackgroundRestrictionPolicy.BUCKET_RESTRICTED;
        check(BackgroundRestrictionPolicy.evaluate(input).level
                == BackgroundRestrictionPolicy.Level.ACTION_REQUIRED, "受限待机分组必须提示处理");
    }

    private static void rareAndDozeAreManual() {
        BackgroundRestrictionPolicy.Input input = ready();
        input.appStandbyBucket = BackgroundRestrictionPolicy.BUCKET_RARE;
        BackgroundRestrictionPolicy.Result rare = BackgroundRestrictionPolicy.evaluate(input);
        check(rare.level == BackgroundRestrictionPolicy.Level.MANUAL, "RARE分组需人工确认");
        input = ready();
        input.deviceIdleMode = true;
        check(BackgroundRestrictionPolicy.evaluate(input).level
                == BackgroundRestrictionPolicy.Level.MANUAL, "Doze 中应提示人工确认");
        input = ready();
        input.powerSaveMode = true;
        check(BackgroundRestrictionPolicy.evaluate(input).level
                == BackgroundRestrictionPolicy.Level.MANUAL, "省电模式应提示人工确认");
    }

    private static void bucketLabelsRemainStable() {
        check(BackgroundRestrictionPolicy.bucketLabel(5).contains("豁免"), "5=豁免");
        check(BackgroundRestrictionPolicy.bucketLabel(10).contains("活跃"), "10=活跃");
        check(BackgroundRestrictionPolicy.bucketLabel(45).contains("受限"), "45=受限");
        check(BackgroundRestrictionPolicy.bucketLabel(-1).contains("未知"), "未知值不得伪装成正常");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
