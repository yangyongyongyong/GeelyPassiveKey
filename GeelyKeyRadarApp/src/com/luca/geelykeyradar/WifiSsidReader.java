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
 * Android 10+ 读取 SSID 需要精确定位权限；系统定位关闭或权限缺失时系统只返回
 * {@code <unknown ssid>}，此时统一返回空串，由 {@link WifiPausePolicy} 保持正常扫描。
 * 本应用只比较名称，不保存、不上传位置或周边 Wi-Fi 列表。
 */
final class WifiSsidReader {

    private WifiSsidReader() {
    }

    /** 当前连接的 Wi-Fi 名称；未连接、无权限或系统隐藏时返回空串。 */
    @SuppressWarnings("deprecation")
    static String readCurrent(Context context) {
        if (context == null) return "";
        try {
            WifiManager manager = (WifiManager) context.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (manager == null) return "";
            WifiInfo info = manager.getConnectionInfo();
            if (info == null || info.getNetworkId() == -1) return "";
            return WifiPausePolicy.normalizeSsid(info.getSSID());
        } catch (Throwable unavailable) {
            return "";
        }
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
