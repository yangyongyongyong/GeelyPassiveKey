package com.luca.geelykeyradar;

/** 官方同包多通知时，动作通知必须优先于普通前台通知。 */
public final class NotificationCandidatePolicyTest {
    public static void main(String[] args) {
        actionNotificationBeatsForeground();
        keyNotificationIdBreaksRemoteViewsTie();
        activePackageAndNewestTimestampAreDeterministic();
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

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
