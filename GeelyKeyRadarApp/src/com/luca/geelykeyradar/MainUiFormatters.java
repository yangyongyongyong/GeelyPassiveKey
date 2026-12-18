package com.luca.geelykeyradar;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 主界面状态与诊断文案格式化器（纯 Java）。
 *
 * 将连续扫描时间线、蓝牙扫描真实状态、Wi-Fi 省电分段摘要与动作快照健康文案从
 * MainActivity 剥离，消除界面层内联字符串拼接并支持纯 Java 单元测试覆盖。
 */
final class MainUiFormatters {

    private MainUiFormatters() {
    }

    /** 连续扫描口径只展示真实系统扫描启动时间，并附最近一次中断证据。 */
    static String scanContinuityLine(boolean serviceBound, boolean scanning,
                                     long continuousScanStartedAtWallMs,
                                     long lastScanInterruptedAtWallMs,
                                     String lastScanInterruptReason,
                                     long nowWallMs) {
        if (!serviceBound) return "连续扫描：等待服务绑定";
        if (!scanning) {
            String interrupted = lastScanInterruptedAtWallMs > 0L
                    ? " · 最近中断 " + formatWallTime(lastScanInterruptedAtWallMs)
                    + interruptReasonLabel(lastScanInterruptReason)
                    : "";
            return "连续扫描：当前未扫描" + interrupted;
        }
        String line = continuousScanStartedAtWallMs > 0L
                ? "连续扫描开始：" + formatWallTime(continuousScanStartedAtWallMs)
                + " · 已持续 " + formatDuration(Math.max(0L, nowWallMs - continuousScanStartedAtWallMs))
                : "连续扫描：本次启动时间未知";
        if (lastScanInterruptedAtWallMs > 0L) {
            line += "\n最近中断：" + formatWallTime(lastScanInterruptedAtWallMs)
                    + interruptReasonLabel(lastScanInterruptReason);
        } else {
            line += "\n最近中断：本次启动以来未记录";
        }
        return line;
    }

    /** 格式化墙钟毫秒时间戳为 yyyy-MM-dd HH:mm:ss。 */
    static String formatWallTime(long wallMs) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date(wallMs));
    }

    /** 格式化持续时长（小时/分钟/秒）。 */
    static String formatDuration(long durationMs) {
        long totalSeconds = Math.max(0L, durationMs) / 1000L;
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        return hours > 0L ? String.format(Locale.ROOT, "%d小时%02d分%02d秒", hours, minutes, seconds)
                : String.format(Locale.ROOT, "%d分%02d秒", minutes, seconds);
    }

    /** 将扫描中断原因枚举码转为中文可读说明。 */
    static String interruptReasonLabel(String reason) {
        if (reason == null || reason.isEmpty()) return "";
        switch (reason) {
            case "SERVICE_DISABLED": return "（用户关闭总开关）";
            case "BLUETOOTH_OFF": return "（系统蓝牙关闭）";
            case "SERVICE_STOPPED": return "（服务停止）";
            case "COMPATIBILITY_CAPTURE_SWITCH": return "（兼容抓包切换）";
            case "HEALTH_RESTART": return "（扫描健康检查重建）";
            case "CONTROL_RECOVERY": return "（车控恢复扫描）";
            case "POWER_SAVE_MODE_SWITCH": return "（省电模式切换）";
            case "WIFI_PAUSE": return "（Wi-Fi 驻留暂停）";
            case "FILTER_OR_MODE_RECONFIGURE": return "（过滤/扫描模式调整）";
            default: return "（" + reason + "）";
        }
    }

    /** 用真实扫描开关状态描述当前是否在扫蓝牙，避免用户只能靠通知文案猜。 */
    static String scanStateText(boolean serviceBound, boolean serviceEnabled,
                                boolean bluetoothOn, boolean scanning, boolean wifiPaused) {
        if (!serviceBound) return "服务未绑定，无法确认";
        if (!serviceEnabled) return "已停止（服务总开关关闭）";
        if (!bluetoothOn) return "无法扫描（系统蓝牙已关闭）";
        if (scanning) {
            return wifiPaused ? "低频扫描中（Wi-Fi 驻留）" : "正在扫描";
        }
        if (wifiPaused) return "正在恢复低频扫描";
        return "未在扫描，正在自动恢复";
    }

    /** 通知/首页共用：区分“仍在指定 Wi-Fi”“已断开/已消失但保留宽限”“附近通道”。 */
    static String wifiPauseStatusShort(boolean serviceBound, String wifiPauseStatus) {
        if (!serviceBound) return "已暂停连续扫描";
        if (wifiPauseStatus == null) return "低频扫描中";
        switch (wifiPauseStatus) {
            case "CONNECTED_DISCONNECTED":
                return "Wi-Fi 已断开，即将恢复全速扫描";
            case "CONNECTED_UNREADABLE":
                return "Wi-Fi 名称暂不可读，保持低频扫描";
            case "NEARBY_LOST":
                return "附近 Wi-Fi 已消失，即将恢复全速扫描";
            case "NEARBY_UNREADABLE":
                return "附近 Wi-Fi 状态暂不可读，保持低频扫描";
            case "NEARBY":
                return "附近命中，低频扫描中，靠近自动全速";
            case "CONNECTED":
                return "低频扫描中，靠近自动全速";
            default:
                return "低频扫描中";
        }
    }

    /** 总览卡片用的单行 Wi-Fi 省电状态说明。 */
    static String wifiPauseStatusLine(boolean serviceBound, boolean wifiPauseEnabled,
                                      boolean wifiNearbyEnabled, boolean wifiPaused,
                                      boolean wifiNearbyHit, String wifiPauseStatus) {
        if (!serviceBound) return "未知";
        if (!wifiPauseEnabled && !wifiNearbyEnabled) return "关闭";
        if (!wifiPaused) {
            return wifiNearbyEnabled && wifiNearbyHit ? "附近已命中，确认中" : "监听中";
        }
        if (wifiPauseStatus == null) return "低频扫描中";
        switch (wifiPauseStatus) {
            case "CONNECTED_DISCONNECTED":
                return "Wi-Fi 已断开 · 即将恢复全速";
            case "CONNECTED_UNREADABLE":
                return "Wi-Fi 名称暂不可读 · 低频扫描";
            case "NEARBY_LOST":
                return "附近 Wi-Fi 已消失 · 即将恢复全速";
            case "NEARBY_UNREADABLE":
                return "附近 Wi-Fi 状态暂不可读 · 低频扫描";
            case "NEARBY":
                return "附近命中 · 低频扫描";
            default:
                return "低频扫描中";
        }
    }

    /** 附近 Wi-Fi 采样状态名转中文，避免界面直接暴露枚举。 */
    static String nearbyStatusLabel(String name) {
        if (name == null || name.isEmpty()) return "尚未采样";
        switch (name) {
            case "OK": return "已读取周边列表";
            case "EMPTY": return "周边暂未扫到 Wi-Fi";
            case "NO_WIFI_SERVICE": return "系统无 Wi-Fi 服务";
            case "WIFI_DISABLED": return "系统 Wi-Fi 已关闭";
            case "NO_PERMISSION": return "缺少 Wi-Fi 权限";
            case "LOCATION_DISABLED": return "系统定位已关闭";
            case "SECURITY_EXCEPTION": return "系统拒绝读取";
            default: return "读取失败";
        }
    }

    /** 将动作快照健康字段转为可读数量与近似占用空间。 */
    static String formatActionSnapshotHealth(String health) {
        String count = "0/100";
        long bytes = 0L;
        for (String field : health == null ? new String[0] : health.split("\\s+")) {
            if (field.startsWith("action_snapshots=")) {
                count = field.substring("action_snapshots=".length());
            } else if (field.startsWith("action_snapshot_bytes=")) {
                try {
                    bytes = Long.parseLong(field.substring("action_snapshot_bytes=".length()));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        String size = bytes >= 1024L * 1024L
                ? String.format(Locale.ROOT, "%.1f MiB", bytes / (1024.0 * 1024.0))
                : String.format(Locale.ROOT, "%.0f KiB", bytes / 1024.0);
        return count.replace("/", " / 最多 ") + " 个 · " + size;
    }
}
