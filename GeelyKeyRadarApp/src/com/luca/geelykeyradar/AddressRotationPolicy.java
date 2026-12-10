package com.luca.geelykeyradar;

/**
 * 车机 MAC 轮换时的身份判断与扫描退避策略（纯 Java）。
 *
 * 背景：GATT 学到的地址与之后广播地址不同的车机（例如 Android 17 + HyperOS 上的
 * Redmi 用户），广播又不带 GeelyVehicleXXX 名称。此前的 HINT 门槛要求 RSSI >= -85
 * 且有车名，导致每条本车广播都被判成 NON_PRIMARY_HINT，gatt_attempt 永远为 0。
 */
final class AddressRotationPolicy {
    private AddressRotationPolicy() {
    }

    /** 历史上的 GATT 地址与当前广播不一致时，视为地址轮换而不是陌生邻车。 */
    static boolean isRotatedFrom(String learnedAddress, String observedAddress) {
        if (!VehicleLearningState.hasAddress(learnedAddress)) return false;
        if (!VehicleLearningState.hasAddress(observedAddress)) return false;
        return !learnedAddress.equalsIgnoreCase(observedAddress);
    }

    /**
     * 地址轮换后，厂商/VIN 线索命中的候选应放宽 RRSI 下限。
     *
     * 只放宽该候选进入“可由官方鉴权验证”的门槛，仍不授予 RSSI 测距资格；
     * 真正的 RSSI 授权依旧要求已学地址命中。
     */
    static boolean allowsRotatedHint(int rssi, boolean stableDiscoveryMatches,
                                     int sightingCount, long observedSpanMs) {
        if (rssi <= -105 || rssi >= 0) return false;
        if (!stableDiscoveryMatches) return false;
        return sightingCount >= 2 && observedSpanMs >= VehicleTargetSelector.OBSERVATION_MS;
    }

    /** 扫描回调长期停滞且已多次硬重置后，退避到分钟级，避免 HyperOS 限频放大问题。 */
    static long backoffMsFor(int consecutiveHardResets, boolean interactive) {
        if (interactive && consecutiveHardResets >= 6) return 30_000L;
        if (consecutiveHardResets >= 8) return 180_000L;
        if (consecutiveHardResets >= 4) return 90_000L;
        return consecutiveHardResets >= 2 ? 45_000L : 0L;
    }

    /** 首页提示：学到地址与当前广播不同且持续多点命中轮换线索时，明确提示正在重新识别。 */
    static boolean shouldShowRotationHint(String learnedAddress, String observedAddress,
                                         int rotatedSightings) {
        return isRotatedFrom(learnedAddress, observedAddress) && rotatedSightings >= 3;
    }

    static String rotationHint(String learnedFingerprint, String observedFingerprint) {
        return "检测到本车蓝牙地址已轮换：已学 " + learnedFingerprint
                + "，当前广播 " + observedFingerprint + "。正在按厂商/VIN 线索重新识别，"
                + "若持续不解锁请在维护页点“重新学习本车”。";
    }
}
