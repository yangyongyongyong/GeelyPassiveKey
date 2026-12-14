package com.luca.geelykeyradar;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiManager;
import android.os.Build;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 读取系统 Wi-Fi 扫描缓存，转换为 {@link WifiNearbyPresence.Observation}。
 *
 * 只调用 {@link WifiManager#getScanResults()} 读取缓存，**不主动 startScan**：
 * Android 9+ 对后台 {@code startScan} 有严格限频（前台 2 分钟 4 次、后台更少），
 * 主动扫描会被系统拒绝并写入日志，而缓存本身已由系统其它应用与定位服务持续刷新，
 * 对「手机在公司」这种分钟级判定完全够用。
 *
 * 权限：Android 13（API 33）起读取扫描结果需要 {@code NEARBY_WIFI_DEVICES} 或定位权限；
 * 更低版本需要 {@code ACCESS_FINE_LOCATION} 且系统定位开启。所有失败都分类返回，
 * 界面据此给出可执行指引，而不是静默不生效。
 */
final class WifiNearbyScanner {

    private WifiNearbyScanner() {
    }

    /** 读取结果分类。 */
    enum Status {
        /** 读到至少一条可用于判定的记录。 */
        OK,
        /** 读到了扫描结果，但当前不存在任何 Wi-Fi 网络。 */
        EMPTY,
        /** 系统没有 Wi-Fi 服务。 */
        NO_WIFI_SERVICE,
        /** 系统 Wi-Fi 总开关关闭。 */
        WIFI_DISABLED,
        /** 缺少读取扫描结果所需权限。 */
        NO_PERMISSION,
        /** 有权限但系统定位关闭（低版本必需）。 */
        LOCATION_DISABLED,
        /** 系统拒绝读取（SecurityException）。 */
        SECURITY_EXCEPTION,
        /** 其它异常。 */
        ERROR;

        /** 给用户看的一行原因与处理建议。 */
        String message() {
            switch (this) {
                case OK:
                    return "已读取周边 Wi-Fi";
                case EMPTY:
                    return "周边暂未扫描到任何 Wi-Fi";
                case NO_WIFI_SERVICE:
                    return "系统没有 Wi-Fi 服务，无法检测周边网络";
                case WIFI_DISABLED:
                    return "系统 Wi-Fi 已关闭，无法检测周边网络；请打开 Wi-Fi（不必连接）";
                case NO_PERMISSION:
                    return "缺少“附近的 Wi-Fi 设备”权限，无法检测周边网络";
                case LOCATION_DISABLED:
                    return "系统定位已关闭，系统不会提供周边 Wi-Fi 列表；请打开定位";
                case SECURITY_EXCEPTION:
                    return "系统拒绝读取周边 Wi-Fi；请检查是否禁止了本应用的 Wi-Fi 权限";
                case ERROR:
                default:
                    return "读取周边 Wi-Fi 失败；请稍后重试";
            }
        }

        /** 是否需要用户授予权限。 */
        boolean needsPermission() {
            return this == NO_PERMISSION;
        }

        /** 是否属于权限/系统开关类问题，而不是「周边确实没有该网络」。 */
        boolean isBlocked() {
            return this == NO_WIFI_SERVICE || this == WIFI_DISABLED
                    || this == NO_PERMISSION || this == LOCATION_DISABLED
                    || this == SECURITY_EXCEPTION;
        }
    }

    /** 读取结果：状态 + 观测列表。 */
    static final class Result {
        final Status status;
        final List<WifiNearbyPresence.Observation> observations;

        Result(Status status, List<WifiNearbyPresence.Observation> observations) {
            this.status = status;
            this.observations = observations == null
                    ? Collections.<WifiNearbyPresence.Observation>emptyList()
                    : observations;
        }

        boolean ok() {
            return status == Status.OK;
        }
    }

    /** 读取系统扫描缓存；不触发主动扫描，避免后台限频。 */
    static Result read(Context context) {
        if (context == null) return new Result(Status.ERROR, null);
        Context app = context.getApplicationContext();
        WifiManager manager;
        try {
            manager = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
        } catch (Throwable unavailable) {
            return new Result(Status.NO_WIFI_SERVICE, null);
        }
        if (manager == null) return new Result(Status.NO_WIFI_SERVICE, null);
        if (!hasScanPermission(app)) return new Result(Status.NO_PERMISSION, null);
        if (needsLocationEnabled(app) && !WifiSsidReader.isLocationEnabled(app)) {
            return new Result(Status.LOCATION_DISABLED, null);
        }
        try {
            if (!manager.isWifiEnabled()) return new Result(Status.WIFI_DISABLED, null);
        } catch (Throwable ignored) {
            // 少数 ROM 在无权限时抛异常，继续尝试读取；真正的失败由下面的 catch 归类。
        }
        List<ScanResult> raw;
        try {
            raw = manager.getScanResults();
        } catch (SecurityException denied) {
            return new Result(Status.SECURITY_EXCEPTION, null);
        } catch (Throwable error) {
            return new Result(Status.ERROR, null);
        }
        if (raw == null || raw.isEmpty()) return new Result(Status.EMPTY, null);
        List<WifiNearbyPresence.Observation> observations = new ArrayList<>(raw.size());
        for (ScanResult item : raw) {
            if (item == null) continue;
            // SSID 为空表示隐藏网络，无法按名称判定。
            if (item.SSID == null || item.SSID.isEmpty()) continue;
            observations.add(new WifiNearbyPresence.Observation(item.SSID, item.BSSID, item.level));
        }
        return observations.isEmpty()
                ? new Result(Status.EMPTY, null)
                : new Result(Status.OK, observations);
    }

    /** Android 13+ 用 NEARBY_WIFI_DEVICES；更低版本只能用精确定位读取扫描结果。 */
    static boolean hasScanPermission(Context context) {
        if (context == null) return false;
        if (Build.VERSION.SDK_INT >= 33) {
            if (context.checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES)
                    == PackageManager.PERMISSION_GRANTED) {
                return true;
            }
            // 用户在 13+ 也可能只授予了定位权限，系统同样允许读取扫描结果。
        }
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** Android 13 起定位不再是读取扫描结果的必要条件。 */
    static boolean needsLocationEnabled(Context context) {
        return Build.VERSION.SDK_INT < 33;
    }

    /** 当前需要申请的运行时权限；已授权时返回空数组。 */
    static String[] missingPermissions(Context context) {
        if (context == null) return new String[0];
        List<String> missing = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33
                && context.checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES)
                != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.NEARBY_WIFI_DEVICES);
        }
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        return missing.toArray(new String[0]);
    }
}
