package com.luca.geelykeyradar;

import java.util.Locale;

/** 不同 ROM 对通知监听的保活路径不同，按品牌给出一条可执行建议。 */
final class NotificationKeepAliveGuide {
    enum Vendor {
        XIAOMI,
        VIVO,
        OPPO,
        HUAWEI,
        HONOR,
        OTHER
    }

    private NotificationKeepAliveGuide() {
    }

    static Vendor detect(String manufacturer, String brand) {
        String raw = ((manufacturer == null ? "" : manufacturer) + " "
                + (brand == null ? "" : brand)).toLowerCase(Locale.ROOT);
        if (raw.contains("xiaomi") || raw.contains("redmi") || raw.contains("poco")) return Vendor.XIAOMI;
        if (raw.contains("vivo") || raw.contains("iqoo")) return Vendor.VIVO;
        if (raw.contains("oppo") || raw.contains("oneplus") || raw.contains("realme")) return Vendor.OPPO;
        if (raw.contains("huawei")) return Vendor.HUAWEI;
        if (raw.contains("honor")) return Vendor.HONOR;
        return Vendor.OTHER;
    }

    static String title(Vendor vendor) {
        switch (vendor) {
            case XIAOMI: return "小米 / Redmi / POCO 保活";
            case VIVO: return "vivo / iQOO 保活";
            case OPPO: return "OPPO / 一加 / realme 保活";
            case HUAWEI: return "华为保活";
            case HONOR: return "荣耀保活";
            default: return "系统后台保活";
        }
    }

    static String steps(Vendor vendor) {
        switch (vendor) {
            case XIAOMI:
                return "手机管家 → 应用管理 → 吉利无感钥匙：允许自启动、省电策略设为“无限制”；最近任务下滑锁定本应用。";
            case VIVO:
                return "i管家 → 应用管理 → 权限管理 → 自启动，允许吉利无感钥匙；设置 → 电池 → 后台耗电管理，设为“允许后台高耗电”。";
            case OPPO:
                return "设置 → 应用 → 吉利无感钥匙：允许自启动、关联启动；电池 → 应用耗电管理：允许后台活动、关闭智能省电；最近任务中锁定应用。";
            case HUAWEI:
            case HONOR:
                return "设置 → 应用 → 应用启动管理 → 吉利无感钥匙：关闭自动管理，手动允许自启动、关联启动和后台活动。";
            default:
                return "请将吉利无感钥匙加入电池优化白名单，并允许自启动和后台活动。";
        }
    }
}
