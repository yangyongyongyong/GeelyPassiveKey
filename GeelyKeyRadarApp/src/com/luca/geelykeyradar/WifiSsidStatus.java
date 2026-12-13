package com.luca.geelykeyradar;

/**
 * 读取当前 Wi-Fi 名称的结果分类（纯 Java，便于单测）。
 *
 * Android 10+ 的 SSID 读取失败并不是同一种原因：缺 {@code ACCESS_WIFI_STATE}、
 * 缺定位权限、系统定位关闭、未连接 Wi-Fi、系统脱敏返回 {@code <unknown ssid>}
 * 都会表现为“读不到名称”，但需要给用户的处理入口完全不同。
 */
enum WifiSsidStatus {
    /** 已读取到可用名称。 */
    OK,
    /** 系统没有 Wi-Fi 服务（极少数裁剪 ROM）。 */
    NO_WIFI_SERVICE,
    /** Manifest 未声明 ACCESS_WIFI_STATE，getConnectionInfo 会抛 SecurityException。 */
    NO_WIFI_STATE_PERMISSION,
    /** 未授予精确定位权限，系统把 SSID 脱敏。 */
    NO_LOCATION_PERMISSION,
    /** 有定位权限但系统定位总开关关闭，系统把 SSID 脱敏。 */
    LOCATION_DISABLED,
    /** 当前没有连接任何 Wi-Fi。 */
    NOT_CONNECTED,
    /** 系统只返回 {@code <unknown ssid>}；常见于后台定位受限或 ROM 额外限制。 */
    UNKNOWN_SSID,
    /** getConnectionInfo 抛出 SecurityException。 */
    SECURITY_EXCEPTION,
    /** 其它异常。 */
    ERROR;

    /** 给用户看的一行原因与处理建议。 */
    String message() {
        switch (this) {
            case OK:
                return "已读取当前 Wi-Fi 名称";
            case NO_WIFI_SERVICE:
                return "系统没有 Wi-Fi 服务，无法读取名称";
            case NO_WIFI_STATE_PERMISSION:
                return "缺少 Wi-Fi 状态权限（ACCESS_WIFI_STATE），请安装修复后的版本";
            case NO_LOCATION_PERMISSION:
                return "未授予定位权限，系统会隐藏 Wi-Fi 名称；请点“记录当前 Wi-Fi”授权";
            case LOCATION_DISABLED:
                return "系统定位已关闭，系统会隐藏 Wi-Fi 名称；请打开定位后重试";
            case NOT_CONNECTED:
                return "当前没有连接 Wi-Fi";
            case UNKNOWN_SSID:
                return "系统未提供 Wi-Fi 名称；请确认定位权限为“始终允许”并保持定位开启";
            case SECURITY_EXCEPTION:
                return "系统拒绝读取 Wi-Fi 状态；请检查是否禁止了本应用的 Wi-Fi/定位权限";
            case ERROR:
            default:
                return "读取 Wi-Fi 名称失败；请稍后重试";
        }
    }

    /** 是否需要先引导用户授予定位权限。 */
    boolean needsLocationPermission() {
        return this == NO_LOCATION_PERMISSION;
    }

    /** 是否需要引导用户打开系统定位开关。 */
    boolean needsLocationEnabled() {
        return this == LOCATION_DISABLED;
    }

    /** 是否属于权限/系统开关类问题，而不是“确实没有连 Wi-Fi”。 */
    boolean isPermissionOrSystemBlocked() {
        return this == NO_WIFI_STATE_PERMISSION
                || this == NO_LOCATION_PERMISSION
                || this == LOCATION_DISABLED
                || this == UNKNOWN_SSID
                || this == SECURITY_EXCEPTION;
    }
}
