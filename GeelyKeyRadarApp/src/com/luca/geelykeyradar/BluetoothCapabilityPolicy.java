package com.luca.geelykeyradar;

/** 蓝牙控制器能力到诊断/实验建议的纯逻辑映射。 */
final class BluetoothCapabilityPolicy {
    static final String MATCH_AGGRESSIVE = "AGGRESSIVE";
    static final String MATCH_STICKY = "STICKY";
    static final long SLOW_ADVERTISING_MEDIAN_MS = 1_500L;

    static final class Input {
        boolean le2mPhySupported;
        boolean leCodedPhySupported;
        boolean offloadedFilteringSupported;
        boolean offloadedScanBatchingSupported;
        boolean extendedAdvertisingSupported;
        boolean crowdedEnvironment;
        long advertisingMedianMs;
    }

    static final class Result {
        final String capabilityLine;
        final String advice;
        final String recommendedMatchMode;
        final boolean canTry2mPhy;

        private Result(String capabilityLine, String advice, String recommendedMatchMode,
                       boolean canTry2mPhy) {
            this.capabilityLine = capabilityLine;
            this.advice = advice;
            this.recommendedMatchMode = recommendedMatchMode;
            this.canTry2mPhy = canTry2mPhy;
        }

        boolean supports2mPhy() {
            return canTry2mPhy;
        }
    }

    private BluetoothCapabilityPolicy() {
    }

    static Result evaluate(Input input) {
        Input value = input == null ? new Input() : input;
        String capabilities = "2M=" + support(value.le2mPhySupported)
                + " · Coded=" + support(value.leCodedPhySupported)
                + " · 硬件过滤=" + support(value.offloadedFilteringSupported)
                + " · 批量扫描=" + support(value.offloadedScanBatchingSupported)
                + " · 扩展广播=" + support(value.extendedAdvertisingSupported);

        StringBuilder advice = new StringBuilder();
        if (!value.offloadedFilteringSupported) {
            advice.append("控制器不做过滤，车多时回调压力更大；保持现有精确 ScanFilter 并减少逐包工作。");
        } else {
            advice.append("硬件过滤可用，车多时由精确 ScanFilter 与单目标选择筛掉邻车。");
        }
        if (value.le2mPhySupported) {
            advice.append(" 连接后可实验 2M PHY，缩短鉴权往返。");
        }
        if (value.leCodedPhySupported) {
            advice.append(" Coded PHY 只适合远距离实验，默认不要开启，否则可能还没靠近就解锁。");
        }
        if (value.extendedAdvertisingSupported) {
            advice.append(" 支持扩展广播，但只有车机实际使用该 PHY 时才需要调整。");
        }
        advice.append(" 扫描匹配固定使用 AGGRESSIVE，避免慢广播车型在车旁罚站。");
        return new Result(capabilities, advice.toString().trim(), MATCH_AGGRESSIVE,
                value.le2mPhySupported);
    }

    /** 统一固定使用 AGGRESSIVE，不再对外暴露或启用易丢首包的 STICKY。 */
    static String matchMode(boolean stableMode) {
        return MATCH_AGGRESSIVE;
    }

    private static String support(boolean supported) {
        return supported ? "支持" : "不支持";
    }
}
