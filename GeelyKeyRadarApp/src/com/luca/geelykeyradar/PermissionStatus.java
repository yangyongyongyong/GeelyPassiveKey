package com.luca.geelykeyradar;

import android.Manifest;
import android.app.ActivityManager;
import android.app.usage.UsageStatsManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.PowerManager;

/** 把 Android 当前权限、监听和保活事实读成 PermissionAudit.Input。 */
final class PermissionStatus {
    static final String PREFS = "permission_guide_prefs";
    static final String KEY_VENDOR_BACKGROUND_CONFIRMED = "vendor_background_confirmed";
    private static final long BG_RESTRICTION_CACHE_MS = 15_000L;
    private static volatile BackgroundRestrictionPolicy.Input cachedBgInput;
    private static volatile long cachedBgAtMonoMs;
    static final String KEY_ACTIVE_STEP = "active_step";
    static final String KEY_SKIPPED_STEPS = "skipped_steps";
    static final String KEY_NOTIFICATION_REQUESTED = "notification_requested";

    private PermissionStatus() {
    }

    static PermissionAudit.Input read(Context context, PassiveKeyService.Status status) {
        PermissionAudit.Input input = new PermissionAudit.Input();
        if (context == null) return input;
        Context app = context.getApplicationContext();
        input.sdkInt = Build.VERSION.SDK_INT;
        input.bluetoothPermission = hasBluetoothPermissions(app);
        BluetoothManager manager = (BluetoothManager) app.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = manager != null ? manager.getAdapter() : BluetoothAdapter.getDefaultAdapter();
        input.bluetoothOn = adapter != null && adapter.isEnabled();
        input.notificationRuntimePermission = hasNotificationRuntimePermission(app);
        input.listenerGranted = KeyNotificationBridgeService.isNotificationListenerEnabled(app);
        input.listenerConnected = KeyNotificationBridgeService.isListenerConnected();
        input.listenerDownMs = KeyNotificationBridgeService.getListenerDownDurationMs();
        input.geelyInstalled = GeelyBridge.isGeelyInstalled(app);

        VehicleIdentityStore store = new VehicleIdentityStore(app);
        input.serviceEnabled = status != null ? status.serviceEnabled : store.isServiceEnabled();
        input.serviceRunning = PassiveKeyService.isRunning();
        BackgroundRestrictionPolicy.Input background = readBackgroundRestrictions(app);
        input.batteryWhitelisted = background.batteryWhitelisted;
        input.backgroundRestricted = background.backgroundRestricted;
        input.appStandbyBucket = background.appStandbyBucket;
        input.lowPowerStandbyEnabled = background.lowPowerStandbyEnabled;
        input.lowPowerStandbyExempt = background.lowPowerStandbyExempt;
        input.powerSaveMode = background.powerSaveMode;
        input.deviceIdleMode = background.deviceIdleMode;
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        input.vendorBackgroundConfirmed = prefs.getBoolean(KEY_VENDOR_BACKGROUND_CONFIRMED, false);
        return input;
    }

    static boolean hasBluetoothPermissions(Context context) {
        if (context == null) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)
                    == PackageManager.PERMISSION_GRANTED
                    && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    static boolean hasNotificationRuntimePermission(Context context) {
        return context == null || Build.VERSION.SDK_INT < 33
                || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    static boolean isBatteryWhitelisted(Context context) {
        if (context == null) return false;
        try {
            PowerManager manager = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            return manager != null && manager.isIgnoringBatteryOptimizations(context.getPackageName());
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 服务主线程心跳诊断专用缓存版，避免每次扫描重建/心跳同步发起多次系统服务 Binder 调用。 */
    static BackgroundRestrictionPolicy.Input readBackgroundRestrictionsCached(Context context) {
        long now = android.os.SystemClock.elapsedRealtime();
        BackgroundRestrictionPolicy.Input cached = cachedBgInput;
        if (cached != null && cachedBgAtMonoMs > 0L && (now - cachedBgAtMonoMs) < BG_RESTRICTION_CACHE_MS) {
            return cached;
        }
        BackgroundRestrictionPolicy.Input fresh = readBackgroundRestrictions(context);
        cachedBgInput = fresh;
        cachedBgAtMonoMs = now;
        return fresh;
    }

    /** 读取电池白名单之外仍可能冻结应用的系统状态；单项失败只标记未知。 */
    static BackgroundRestrictionPolicy.Input readBackgroundRestrictions(Context context) {
        BackgroundRestrictionPolicy.Input input = new BackgroundRestrictionPolicy.Input();
        if (context == null) return input;
        Context app = context.getApplicationContext();
        input.batteryWhitelisted = isBatteryWhitelisted(app);
        try {
            UsageStatsManager usage = (UsageStatsManager) app.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usage != null && Build.VERSION.SDK_INT >= 28) {
                input.appStandbyBucket = usage.getAppStandbyBucket();
            }
        } catch (Throwable ignored) {
            input.appStandbyBucket = BackgroundRestrictionPolicy.BUCKET_UNKNOWN;
        }
        try {
            ActivityManager activity = (ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
            if (activity != null && Build.VERSION.SDK_INT >= 28) {
                input.backgroundRestricted = activity.isBackgroundRestricted();
            }
        } catch (Throwable ignored) {
        }
        try {
            PowerManager power = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
            if (power != null) {
                input.powerSaveMode = power.isPowerSaveMode();
                input.deviceIdleMode = power.isDeviceIdleMode();
                if (Build.VERSION.SDK_INT >= 33) {
                    input.lowPowerStandbyEnabled = power.isLowPowerStandbyEnabled();
                }
                if (Build.VERSION.SDK_INT >= 34) {
                    input.lowPowerStandbyExempt = power.isExemptFromLowPowerStandby();
                }
            }
        } catch (Throwable ignored) {
        }
        return input;
    }

    static boolean vendorBackgroundConfirmed(Context context) {
        return context != null && context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_VENDOR_BACKGROUND_CONFIRMED, false);
    }

    static void setVendorBackgroundConfirmed(Context context, boolean confirmed) {
        if (context == null) return;
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_VENDOR_BACKGROUND_CONFIRMED, confirmed).apply();
    }
}
