package com.luca.geelykeyradar;

/** 同一官方包可能同时存在钥匙通知和“正在运行”前台通知，只优先解析可操作的那条。 */
final class NotificationCandidatePolicy {
    private NotificationCandidatePolicy() {
    }

    /** 标准动作权重最高；钥匙通知固定 id=5 次之，普通持续通知不能覆盖按钮通知。 */
    static int score(boolean activePackage, boolean keyNotification,
                     boolean hasUnlockAction, boolean hasLockAction,
                     boolean hasRemoteViews, boolean ongoing, long postTimeMs) {
        int score = activePackage ? 10_000 : 0;
        if (hasUnlockAction) score += 3_000;
        if (hasLockAction) score += 3_000;
        if (keyNotification) score += 2_000;
        if (hasRemoteViews) score += 100;
        if (ongoing) score += 10;
        return score;
    }

    /** 同分时取更新时间更晚的通知，避免旧快照覆盖新 token。 */
    static boolean shouldReplace(int candidateScore, long candidatePostTime,
                                 int bestScore, long bestPostTime) {
        return candidateScore > bestScore
                || (candidateScore == bestScore && candidatePostTime > bestPostTime);
    }

    /** 过滤无任何自定义视图与动作的空壳通知或分组摘要，避免重启瞬间占位通知污染候选分数。 */
    static boolean isActionableNotification(boolean groupSummary, boolean hasContentView,
                                            boolean hasBigContentView, boolean hasHeadsUpView,
                                            boolean hasActions) {
        if (groupSummary && !hasContentView && !hasBigContentView && !hasHeadsUpView) {
            return false;
        }
        return hasContentView || hasBigContentView || hasHeadsUpView || hasActions;
    }

    /** 通知缺失，或官方已连接/鉴权就绪但尚未捕获到任何当前按钮时，继续周期补扫。 */
    static boolean shouldRescanForButtons(boolean listenerConnected, boolean notificationPresent,
                                          boolean officialConnected, boolean gattAuthReady,
                                          boolean hasCurrentButton) {
        if (!listenerConnected) return false;
        if (!notificationPresent) return true;
        return (officialConnected || gattAuthReady) && !hasCurrentButton;
    }
}
