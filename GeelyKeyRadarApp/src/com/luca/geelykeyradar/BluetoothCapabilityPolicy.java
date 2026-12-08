package com.luca.geelykeyradar;

/** 蓝牙控制器能力到诊断/实验建议的纯逻辑映射。 */
final class BluetoothCapabilityPolicy {
    static final String MATCH_AGGRESSIVE = "AGGRESSIVE";
    static final String MATCH_STICKY = "STICKY";

    static final class Input {
        boolean le2mPhySupported;
        boolean leCodedPhySupported;
        boolean offloadedFilteringSupported;
        boolean offloadedScanBatchingSupported;
        boolean extendedAdvertisingSupported;
        boolean crowdedEnvironment;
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
            advice.append("硬件过滤可用，车多时应让控制器先筛掉邻车。");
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
        String matchMode = value.crowdedEnvironment && value.offloadedFilteringSupported
                ? MATCH_STICKY : MATCH_AGGRESSIVE;
        if (MATCH_STICKY.equals(matchMode)) {
            advice.append(" 车多场景建议 A/B 对比 STICKY（更稳但可能更慢）。");
        }
        return new Result(capabilities, advice.toString().trim(), matchMode,
                value.le2mPhySupported);
    }

    static String matchMode(boolean stableMode) {
        return stableMode ? MATCH_STICKY : MATCH_AGGRESSIVE;
    }

    private static String support(boolean supported) {
        return supported ? "支持" : "不支持";
    }
}
