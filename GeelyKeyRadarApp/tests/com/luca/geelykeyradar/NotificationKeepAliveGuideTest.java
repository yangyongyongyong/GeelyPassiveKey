package com.luca.geelykeyradar;

/** OEM 通知监听保活指引回归。 */
public final class NotificationKeepAliveGuideTest {
    public static void main(String[] args) {
        check(NotificationKeepAliveGuide.detect("Xiaomi", "Redmi")
                == NotificationKeepAliveGuide.Vendor.XIAOMI, "Xiaomi/Redmi");
        check(NotificationKeepAliveGuide.detect("vivo", "iQOO")
                == NotificationKeepAliveGuide.Vendor.VIVO, "vivo/iQOO");
        check(NotificationKeepAliveGuide.detect("OPPO", "OnePlus")
                == NotificationKeepAliveGuide.Vendor.OPPO, "OPPO/OnePlus");
        check(NotificationKeepAliveGuide.detect("HUAWEI", "HONOR")
                == NotificationKeepAliveGuide.Vendor.HUAWEI, "Huawei must match before generic");
        check(NotificationKeepAliveGuide.detect("HONOR", "HONOR")
                == NotificationKeepAliveGuide.Vendor.HONOR, "Honor");
        check(NotificationKeepAliveGuide.detect("Google", "Pixel")
                == NotificationKeepAliveGuide.Vendor.OTHER, "Unknown");
        check(NotificationKeepAliveGuide.steps(NotificationKeepAliveGuide.Vendor.XIAOMI).contains("自启动"),
                "Xiaomi steps mention autostart");
        check(NotificationKeepAliveGuide.steps(NotificationKeepAliveGuide.Vendor.VIVO).contains("后台高耗电"),
                "vivo steps mention background power");
        check(NotificationKeepAliveGuide.steps(NotificationKeepAliveGuide.Vendor.OPPO).contains("后台活动"),
                "OPPO steps mention background activity");
        System.out.println("NotificationKeepAliveGuideTest passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
