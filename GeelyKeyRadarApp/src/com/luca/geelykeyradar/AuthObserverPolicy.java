package com.luca.geelykeyradar;

/** 官方 V2 鉴权期间是否暂缓本应用旁路 GATT 观察，避免争用车机单连接槽。 */
final class AuthObserverPolicy {
    /** 弱信号、未学习车辆仍沿用原观察窗口，兼顾首次识别与鉴权兜底。 */
    static final long DEFAULT_DELAY_MS = 1_500L;
    /** 已学习车辆、自动解锁开启且首包已到解锁阈值时，优先让官方独占鉴权链路。 */
    static final long NEAR_UNLOCK_YIELD_MS = 5_000L;
    /** 用于让路判定的广播/RSSI 新鲜度上限。 */
    static final long MAX_RSSI_AGE_MS = 10_000L;

    enum Reason {
        YIELD_TO_OFFICIAL_AUTH,
        DEFAULT
    }

    static final class Decision {
        final long delayMs;
        final Reason reason;

        Decision(long delayMs, Reason reason) {
            this.delayMs = delayMs;
            this.reason = reason;
        }
    }

    private AuthObserverPolicy() {
    }

    /**
     * 综合已授权采样与当前 ACL 对端最近广播样本；MAC 轮换首包尚未进 RssiPipeline 时，
     * 也能用唤醒首包 RSSI 识别贴脸解锁并让路给官方 V2 鉴权。
     */
    static int effectiveRssi(int lastRawRssi, long lastSampleAgeMs,
                             int peerAdRssi, long peerAdAgeMs) {
        boolean rawValid = isFreshValidRssi(lastRawRssi, lastSampleAgeMs);
        boolean peerValid = isFreshValidRssi(peerAdRssi, peerAdAgeMs);
        if (rawValid && peerValid) return Math.max(lastRawRssi, peerAdRssi);
        if (rawValid) return lastRawRssi;
        if (peerValid) return peerAdRssi;
        return -127;
    }

    private static boolean isFreshValidRssi(int rssi, long ageMs) {
        return rssi > -105 && rssi < 0 && ageMs >= 0L && ageMs <= MAX_RSSI_AGE_MS;
    }

    /** 仅对“已学习 + 自动解锁开启 + 当前广播已过解锁阈值”的明确近场场景让路。 */
    static Decision decide(boolean identityLearned, boolean autoUnlockEnabled,
                           int rawRssi, float unlockDbm) {
        boolean nearUnlock = rawRssi > -127 && rawRssi >= unlockDbm;
        if (identityLearned && autoUnlockEnabled && nearUnlock) {
            return new Decision(NEAR_UNLOCK_YIELD_MS, Reason.YIELD_TO_OFFICIAL_AUTH);
        }
        return new Decision(DEFAULT_DELAY_MS, Reason.DEFAULT);
    }
}
