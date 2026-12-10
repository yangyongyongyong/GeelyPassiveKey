package com.luca.geelykeyradar;

/**
 * 小组件通道不依赖官方 ACL：通知不可用时仍应按锁态门控放行。
 * 回归 ece4739f：widget=ready/PI/LOCKED，但 official_connected=false 导致小组件被一票否决。
 */
public final class WidgetRouteWithoutAclTest {
    public static void main(String[] args) {
        widgetRouteWorksWithoutNotification();
        widgetStillRequiresFreshOppositeState();
        widgetDisabledOrMissingTokenStaysBlocked();
        System.out.println("WidgetRouteWithoutAclTest passed");
    }

    private static void widgetRouteWorksWithoutNotification() {
        check(WidgetTokenPolicy.selectRoute(PassiveKeyLogic.Action.UNLOCK, false,
                        true, true, "LOCKED", 1_000L, 2_000L)
                        == WidgetTokenPolicy.Route.WIDGET,
                "通知不可用但小组件就绪时应走 WIDGET");
        check(WidgetTokenPolicy.selectRoute(PassiveKeyLogic.Action.LOCK, false,
                        true, true, "UNLOCKED", 1_000L, 2_000L)
                        == WidgetTokenPolicy.Route.WIDGET,
                "上锁同样应走 WIDGET");
    }

    private static void widgetStillRequiresFreshOppositeState() {
        check(WidgetTokenPolicy.selectRoute(PassiveKeyLogic.Action.UNLOCK, false,
                        true, true, "LOCKED", 1_000L,
                        1_000L + WidgetTokenPolicy.MAX_LOCK_HINT_AGE_MS + 1L)
                        == WidgetTokenPolicy.Route.NONE, "过期锁态不得发送");
        check(WidgetTokenPolicy.selectRoute(PassiveKeyLogic.Action.UNLOCK, false,
                        true, true, "UNLOCKED", 1_000L, 2_000L)
                        == WidgetTokenPolicy.Route.NONE, "已解锁不得再解锁");
        check(WidgetTokenPolicy.selectRoute(PassiveKeyLogic.Action.UNLOCK, false,
                        true, true, "UNKNOWN", 1_000L, 2_000L)
                        == WidgetTokenPolicy.Route.NONE, "未知锁态不得发送");
    }

    private static void widgetDisabledOrMissingTokenStaysBlocked() {
        check(WidgetTokenPolicy.selectRoute(PassiveKeyLogic.Action.UNLOCK, false,
                        false, true, "LOCKED", 1_000L, 2_000L)
                        == WidgetTokenPolicy.Route.NONE, "未启用小组件备用不得发送");
        check(WidgetTokenPolicy.selectRoute(PassiveKeyLogic.Action.UNLOCK, false,
                        true, false, "LOCKED", 1_000L, 2_000L)
                        == WidgetTokenPolicy.Route.NONE, "未捕获 token 不得发送");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
