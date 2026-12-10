package com.luca.geelykeyradar;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

/**
 * App Functions 组件的运行时启用。
 *
 * 服务类本身继承 API 36 的 AppFunctionService，默认在 Manifest 中禁用，
 * 只有 Android 16+ 才启用，避免旧系统加载不存在的平台类。
 */
final class AssistantAppFunctionSupport {
    private static final String SERVICE =
            "com.luca.geelykeyradar.AssistantAppFunctionService";

    private AssistantAppFunctionSupport() {
    }

    static void ensureEnabled(Context context) {
        if (context == null || Build.VERSION.SDK_INT < 36) return;
        try {
            context.getPackageManager().setComponentEnabledSetting(
                    new ComponentName(context, SERVICE),
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP);
        } catch (Throwable ignored) {
            // 助手能力启用失败不能影响无感钥匙主链路。
        }
    }
}
