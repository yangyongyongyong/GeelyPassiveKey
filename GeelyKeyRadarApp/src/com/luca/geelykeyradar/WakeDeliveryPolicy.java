package com.luca.geelykeyradar;

/**
 * 官方唤醒“已接受但从未建连”的判定（纯 Java）。
 *
 * 实测（ece4739f）：87 次 SEND_SELECTED 全部 accepted=true，但 WAKE_ACL_WINDOW
 * 连续 acl_seen=false，ACL 一次都没建立。这不是广播筛选问题，而是官方端收下参数
 * 后没有发起连接；必须让用户看到可执行提示，而不是继续干等。
 */
final class WakeDeliveryPolicy {
    /** 连续多少次已接受的唤醒仍无 ACL，才提示用户。 */
    static final int NO_ACL_THRESHOLD = 6;
    static final long NOTICE_COOLDOWN_MS = 30 * 60 * 1000L;

    private WakeDeliveryPolicy() {
    }

    static boolean shouldWarn(int acceptedWakesWithoutAcl) {
        return acceptedWakesWithoutAcl >= NO_ACL_THRESHOLD;
    }

    /** 同一提示 30 分钟内只出现一次，避免每次唤醒都弹。 */
    static boolean canNotify(long lastNoticeAtMs, long nowMs) {
        return lastNoticeAtMs <= 0L || nowMs < lastNoticeAtMs
                || nowMs - lastNoticeAtMs >= NOTICE_COOLDOWN_MS;
    }

    static String hint() {
        return "官方 App 已接受本车蓝牙参数，但一直没有建立连接。"
                + "请打开银河 App 手动断开再连接一次蓝牙钥匙；若仍不行，"
                + "请在维护页开启“官方小组件备用”，并上报日志。";
    }

    static String diagnostic(int consecutiveAcceptedWithoutAcl) {
        return "consecutive_accepted=" + consecutiveAcceptedWithoutAcl
                + " verdict=" + (shouldWarn(consecutiveAcceptedWithoutAcl) ? "NO_ACL" : "OK");
    }
}
