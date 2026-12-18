package com.luca.geelykeyradar;

/**
 * 前台常驻通知文案决策（纯 Java）。
 *
 * 将上锁未确认告警、权限缺失、监听掉绑恢复、Wi-Fi 省电宽限与插线禁控的优先级收拢到一处，
 * 确保主服务仅负责投递去重，不把业务状态树散落在 Android Notification 构建方法里。
 */
final class ServiceNotificationText {

    static final class Input {
        boolean serviceEnabled;
        boolean notificationAccess;
        boolean listenerConnected;
        long listenerDownMs;
        long listenerRebindGraceMs = PermissionAudit.LISTENER_REBIND_GRACE_MS;
        boolean geelyConnected;
        boolean identityLearned;
        String lastZone = "";
        boolean wifiPaused;
        String wifiPauseSummary = "";
        boolean chargingBlocked;
        boolean lockUnconfirmedAlertActive;
        String officialAppNameForAlert = "官方";
    }

    private ServiceNotificationText() {
    }

    /** 按严格业务优先级生成常驻通知主文。 */
    static String build(Input in) {
        if (in == null) return "";
        if (in.lockUnconfirmedAlertActive) {
            String app = in.officialAppNameForAlert == null || in.officialAppNameForAlert.trim().isEmpty()
                    ? "官方" : in.officialAppNameForAlert.trim();
            return "⚠ 上锁未确认 · 请用" + app + " App 手动锁车";
        }
        if (!in.serviceEnabled) {
            return "无感进出服务已手动关闭";
        }
        if (!in.notificationAccess) {
            return "通知使用权未开启 · 打开App授权";
        }
        if (!in.listenerConnected) {
            return in.listenerDownMs < in.listenerRebindGraceMs
                    ? "通知桥接正在恢复 · 授权仍然保留"
                    : "通知桥接未绑定 · 点此打开App修复";
        }
        if (!in.geelyConnected) {
            if (in.wifiPaused) {
                return in.wifiPauseSummary == null || in.wifiPauseSummary.isEmpty()
                        ? "低频扫描中 · 等待车辆信号" : in.wifiPauseSummary;
            }
            if (in.chargingBlocked) {
                return "插线禁控解闭锁 · 蓝牙仍在扫描";
            }
            return in.identityLearned
                    ? "等待银河蓝牙连接 · " + (in.lastZone == null ? "" : in.lastZone)
                    : "正在学习本车蓝牙身份";
        }
        return "银河已连接 · " + (in.lastZone == null ? "" : in.lastZone);
    }
}
