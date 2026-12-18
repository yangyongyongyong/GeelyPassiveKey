package com.luca.geelykeyradar;

/** 官方同包多通知时，动作通知必须优先于普通前台通知。 */
public final class NotificationCandidatePolicyTest {
    public static void main(String[] args) {
        actionNotificationBeatsForeground();
        keyNotificationIdBreaksRemoteViewsTie();
        activePackageAndNewestTimestampAreDeterministic();
        actionableFilterAndButtonRescanPolicy();
        System.out.println("NotificationCandidatePolicyTest passed");
    }

    private static void actionNotificationBeatsForeground() {
        int foreground = NotificationCandidatePolicy.score(true, false,
                false, false, false, true, 1_000L);
        int actionable = NotificationCandidatePolicy.score(true, false,
                true, true, false, true, 900L);
        check(actionable > foreground, "带解锁/上锁标准动作的通知必须优先");
    }

    private static void keyNotificationIdBreaksRemoteViewsTie() {
        int key = NotificationCandidatePolicy.score(false, true,
                false, false, true, true, 1_000L);
        int generic = NotificationCandidatePolicy.score(false, false,
                false, false, true, true, 2_000L);
        check(key > generic, "无动作时应优先固定钥匙通知 id=5");
    }

    private static void activePackageAndNewestTimestampAreDeterministic() {
        int active = NotificationCandidatePolicy.score(true, false, false, false, true, true, 1L);
        int other = NotificationCandidatePolicy.score(false, true, false, false, true, true, 9L);
        check(active > other, "当前官方包优先于其他品牌后台通知");
        check(NotificationCandidatePolicy.shouldReplace(10, 2_000L, 10, 1_000L),
                "同分时更新时间较新的通知胜出");
        check(!NotificationCandidatePolicy.shouldReplace(9, 3_000L, 10, 1_000L),
                "分数较低时不能靠更新时间覆盖");
    }

    private static void actionableFilterAndButtonRescanPolicy() {
        check(!NotificationCandidatePolicy.isActionableNotification(true, false, false, false, false),
                "空分组摘要不能参与候选竞争");
        check(!NotificationCandidatePolicy.isActionableNotification(false, false, false, false, false),
                "无RemoteViews且无标准Action的占位通知不能污染最高分");
        check(NotificationCandidatePolicy.isActionableNotification(false, true, false, false, false),
                "带contentView的通知可参与解析");
        check(NotificationCandidatePolicy.isActionableNotification(false, false, true, false, false),
                "带bigContentView的通知可参与解析");
        check(NotificationCandidatePolicy.isActionableNotification(false, false, false, false, true),
                "带标准Action的通知可参与解析");
        check(NotificationCandidatePolicy.shouldRescanForButtons(true, false, false, false, false),
                "监听在线但缺通知时必须允许补扫");
        check(NotificationCandidatePolicy.shouldRescanForButtons(true, true, true, false, false),
                "通知在线且官方已连接但尚未抓到当前按钮时应继续补扫");
        check(NotificationCandidatePolicy.shouldRescanForButtons(true, true, false, true, false),
                "GATT鉴权已就绪但通知按钮尚未出现时应继续补扫");
        check(!NotificationCandidatePolicy.shouldRescanForButtons(true, true, true, true, true),
                "已抓到当前按钮后不再无谓周期重扫");
        check(!NotificationCandidatePolicy.shouldRescanForButtons(true, true, false, false, false),
                "官方未连接且通知已存在时不必高频轮询");
        check(!NotificationCandidatePolicy.shouldRescanForButtons(false, false, false, false, false),
                "监听未绑定时不触发重扫");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
