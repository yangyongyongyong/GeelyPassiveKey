package com.luca.geelykeyradar;

/** Wi-Fi 名称读取失败分类的纯 Java 回归测试。 */
public final class WifiSsidStatusTest {
    public static void main(String[] args) {
        everyStatusHasMessage();
        onlyMissingPermissionAsksForPermission();
        onlyLocationOffAsksToOpenLocation();
        blockedStatusesAreDiagnosable();
        check(WifiSsidStatus.OK.message().contains("已读取"), "成功状态应给出正向文案");
        System.out.println("WifiSsidStatusTest passed");
    }

    private static void everyStatusHasMessage() {
        for (WifiSsidStatus status : WifiSsidStatus.values()) {
            String message = status.message();
            check(message != null && !message.trim().isEmpty(),
                    "状态 " + status + " 必须有可展示说明");
        }
    }

    private static void onlyMissingPermissionAsksForPermission() {
        check(WifiSsidStatus.NO_LOCATION_PERMISSION.needsLocationPermission(),
                "缺定位权限应引导申请");
        for (WifiSsidStatus status : WifiSsidStatus.values()) {
            if (status == WifiSsidStatus.NO_LOCATION_PERMISSION) continue;
            check(!status.needsLocationPermission(),
                    "只有缺定位权限才应申请权限，实际=" + status);
        }
    }

    private static void onlyLocationOffAsksToOpenLocation() {
        check(WifiSsidStatus.LOCATION_DISABLED.needsLocationEnabled(),
                "系统定位关闭应引导打开定位");
        for (WifiSsidStatus status : WifiSsidStatus.values()) {
            if (status == WifiSsidStatus.LOCATION_DISABLED) continue;
            check(!status.needsLocationEnabled(),
                    "只有定位关闭才应跳系统定位设置，实际=" + status);
        }
    }

    private static void blockedStatusesAreDiagnosable() {
        check(WifiSsidStatus.NO_WIFI_STATE_PERMISSION.isPermissionOrSystemBlocked(),
                "缺 ACCESS_WIFI_STATE 必须能诊断，不能混同为未连接");
        check(WifiSsidStatus.SECURITY_EXCEPTION.isPermissionOrSystemBlocked(),
                "SecurityException 必须能诊断");
        check(WifiSsidStatus.UNKNOWN_SSID.isPermissionOrSystemBlocked(),
                "系统脱敏必须能诊断");
        check(!WifiSsidStatus.NOT_CONNECTED.isPermissionOrSystemBlocked(),
                "确实未连接 Wi-Fi 不应提示权限问题");
        check(!WifiSsidStatus.OK.isPermissionOrSystemBlocked(),
                "成功读取不应提示权限问题");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
