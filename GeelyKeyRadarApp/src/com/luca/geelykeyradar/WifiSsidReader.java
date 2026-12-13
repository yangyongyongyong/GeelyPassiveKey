package com.luca.geelykeyradar;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;

/**
 * 读取当前 Wi-Fi 名称（SSID）。
 *
 * Android 10+ 读取 SSID 需要精确定位权限；缺少 {@code ACCESS_WIFI_STATE} 时
 * {@link WifiManager#getConnectionInfo()} 会直接抛出 SecurityException。过去所有失败都被
 * 合并成空串，界面只能显示“读不到”，用户无法判断该补哪个权限。这里把失败原因分类返回，
 * 读取成功仍走 {@link #readCurrent(Context)} 的兼容入口。
 *
 * 本应用只比较名称，不保存、不上传位置或周边 Wi-Fi 列表。
 */
final class WifiSsidReader {

    private WifiSsidReader() {
    }

    /** 当前连接的 Wi-Fi 名称；未连接、无权限或系统隐藏时返回空串。 */
    @SuppressWarnings("deprecation")
    static String readCurrent(Context context) {
        Result result = read(context);
        return result.status == WifiSsidStatus.OK ? result.ssid : "";
    }

    /** 完整的读取结果：状态 + 可用名称。 */
    static final class Result {
        final WifiSsidStatus status;
        final String ssid;

        Result(WifiSsidStatus status, String ssid) {
            this.status = status;
            this.ssid = ssid == null ? "" : ssid;
        }

        boolean ok() {
            return status == WifiSsidStatus.OK && !ssid.isEmpty();
        }
    }

    /**
     * 按“服务 → 权限 → 连接 → 脱敏”的顺序定位失败原因，便于界面给出准确入口。
     */
    @SuppressWarnings("deprecation")
    static Result read(Context context) {
        if (context == null) return new Result(WifiSsidStatus.ERROR, "");
        Context app = context.getApplicationContext();
        WifiManager manager;
        try {
            manager = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
        } catch (Throwable unavailable) {
            return new Result(WifiSsidStatus.NO_WIFI_SERVICE, "");
        }
        if (manager == null) return new Result(WifiSsidStatus.NO_WIFI_SERVICE, "");
        if (!hasWifiStatePermission(app)) {
            return new Result(WifiSsidStatus.NO_WIFI_STATE_PERMISSION, "");
        }
        if (!hasSsidPermission(app)) {
            return new Result(WifiSsidStatus.NO_LOCATION_PERMISSION, "");
        }
        WifiInfo info;
        try {
            info = manager.getConnectionInfo();
        } catch (SecurityException denied) {
            return new Result(WifiSsidStatus.SECURITY_EXCEPTION, "");
        } catch (Throwable error) {
            return new Result(WifiSsidStatus.ERROR, "");
        }
        if (info == null || info.getNetworkId() == -1) {
            return new Result(WifiSsidStatus.NOT_CONNECTED, "");
        }
        String raw;
        try {
            raw = info.getSSID();
        } catch (SecurityException denied) {
            return new Result(WifiSsidStatus.SECURITY_EXCEPTION, "");
        } catch (Throwable error) {
            return new Result(WifiSsidStatus.ERROR, "");
        }
        String normalized = WifiPausePolicy.normalizeSsid(raw);
        if (normalized.isEmpty()) {
            // 系统把 SSID 脱敏；定位关闭是最常见原因，单独提示可直接修复的入口。
            return new Result(isLocationEnabled(app)
                    ? WifiSsidStatus.UNKNOWN_SSID : WifiSsidStatus.LOCATION_DISABLED, "");
        }
        return new Result(WifiSsidStatus.OK, normalized);
    }

    /** ACCESS_WIFI_STATE 是普通权限，缺失时 getConnectionInfo 直接抛 SecurityException。 */
    static boolean hasWifiStatePermission(Context context) {
        if (context == null) return false;
        return context.checkSelfPermission(Manifest.permission.ACCESS_WIFI_STATE)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** 读取 SSID 所需的精确定位权限（Android 12+ 不再用于 BLE 扫描，仅用于 Wi-Fi 名称）。 */
    static boolean hasSsidPermission(Context context) {
        if (context == null) return false;
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** 系统定位总开关；关闭时即使有权限，系统也会隐藏 SSID。 */
    static boolean isLocationEnabled(Context context) {
        if (context == null) return false;
        try {
            LocationManager manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
            if (manager == null) return false;
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                return manager.isLocationEnabled();
            }
            return manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
                    || manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        } catch (Throwable unavailable) {
            return false;
        }
    }
}
