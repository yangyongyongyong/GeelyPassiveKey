package com.luca.geelykeyradar;

import java.util.Locale;

/**
 * ColorOS / OxygenOS / realme UI 后台强停的纯逻辑识别（OPPO、一加、realme 共用）。
 *
 * ColorOS 有两类不经过用户确认的终止：
 * - o-kill：厂商自有杀手，进程退出说明形如 o-kill(40)，前台服务也可能被杀；
 * - com.oplus.battery：电池管理强停，系统退出原因可能伪装成 USER_REQUESTED。
 * 这两类都不能当成“用户主动杀后台”，否则首页会安静地漏报。
 */
final class OppoBackgroundPolicy {
    enum ExitKind {
        NONE,
        O_KILL,
        BATTERY_FORCE_STOP
    }

    private OppoBackgroundPolicy() {
    }

    static boolean isOppoFamily(String manufacturer, String brand) {
        String raw = ((manufacturer == null ? "" : manufacturer) + " "
                + (brand == null ? "" : brand)).toLowerCase(Locale.ROOT);
        return raw.contains("oppo") || raw.contains("oneplus")
                || raw.contains("realme") || raw.contains("oplus");
    }

    /** 只认明确的厂商说明；普通用户强停不含 o-kill / com.oplus.battery。 */
    static ExitKind classifyExit(int reasonCode, String description) {
        String detail = description == null ? "" : description.toLowerCase(Locale.ROOT);
        if (detail.contains("o-kill")) return ExitKind.O_KILL;
        if (detail.contains("com.oplus.battery")
                && (detail.contains("stop") || reasonCode == 10 || reasonCode == 11)) {
            return ExitKind.BATTERY_FORCE_STOP;
        }
        return ExitKind.NONE;
    }

    static String title(ExitKind kind) {
        switch (kind) {
            case O_KILL: return "ColorOS 后台限制（o-kill）";
            case BATTERY_FORCE_STOP: return "ColorOS 电池管理强停";
            default: return "";
        }
    }

    static String detail(ExitKind kind) {
        switch (kind) {
            case O_KILL:
                return "上一次进程被 ColorOS 的 o-kill 机制终止，不是用户操作；前台服务也可能被终止。";
            case BATTERY_FORCE_STOP:
                return "上一次进程被 ColorOS 电池管理（com.oplus.battery）强制停止，不是用户操作。";
            default:
                return "";
        }
    }

    /** 用户可直接照做的 ColorOS 设置顺序。 */
    static String guideSteps() {
        return "1. 设置 → 应用 → 吉利无感钥匙 → 自启动：允许\n"
                + "2. 同一页 → 关联启动：允许\n"
                + "3. 设置 → 电池 → 应用耗电管理 → 允许后台活动，关闭智能省电限制\n"
                + "4. 最近任务中长按本应用卡片（或点菜单）→ 锁定\n"
                + "5. 若仍出现 o-kill：重启手机后再观察；低电量或长期未使用时 ColorOS 可能再次限制";
    }
}
