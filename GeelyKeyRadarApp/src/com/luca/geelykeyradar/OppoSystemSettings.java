package com.luca.geelykeyradar;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

/**
 * ColorOS 设置页入口。
 *
 * 组件名来自公开项目（nectarlink、legado、miao）在 OPPO / 一加 / realme 上的实测列表；
 * ColorOS 版本之间入口会改名，因此按顺序逐个尝试，全部失败再由调用方回退应用详情。
 * 不做 resolveActivity 预判：Android 11+ 包可见性会误报“不可用”。
 */
final class OppoSystemSettings {
    private static final String[][] BATTERY_TARGETS = {
            {"com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerControlActivity"},
            {"com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity"},
            {"com.oplus.battery", "com.oplus.powermanager.fuelgaurd.ui.PowerUsageModelActivity"},
            {"com.oplus.battery", "com.oplus.battery.BatteryActivity"},
            {"com.coloros.oppoguardelf", "com.coloros.powermanager.fuelgaue.PowerUsageModelActivity"},
            {"com.coloros.oppoguardelf", "com.coloros.powermanager.fuelgaurd.ui.PowerUsageModelActivity"},
            {"com.coloros.battery", "com.coloros.powermanager.fuelgaurd.ui.PowerUsageModelActivity"}
    };

    private static final String[][] STARTUP_TARGETS = {
            {"com.coloros.safecenter",
                    "com.coloros.safecenter.permission.startup.StartupAppListActivity"},
            {"com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"},
            {"com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"}
    };

    private OppoSystemSettings() {
    }

    static boolean isOppoFamily() {
        return OppoBackgroundPolicy.isOppoFamily(Build.MANUFACTURER, Build.BRAND);
    }

    static boolean openBatterySettings(Context context) {
        if (context == null) return false;
        Intent detail = new Intent("oplus.intent.action.APP_BATTERY_DETAIL")
                .putExtra("package_name", context.getPackageName());
        if (launch(context, detail)) return true;
        return launchTargets(context, BATTERY_TARGETS);
    }

    static boolean openStartupSettings(Context context) {
        return context != null && launchTargets(context, STARTUP_TARGETS);
    }

    static void openAppDetails(Context context) {
        if (context == null) return;
        try {
            context.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + context.getPackageName()))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable ignored) {
        }
    }

    private static boolean launchTargets(Context context, String[][] targets) {
        for (String[] target : targets) {
            Intent intent = new Intent().setComponent(new ComponentName(target[0], target[1]))
                    .putExtra("package_name", context.getPackageName());
            if (launch(context, intent)) return true;
        }
        return false;
    }

    private static boolean launch(Context context, Intent intent) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
