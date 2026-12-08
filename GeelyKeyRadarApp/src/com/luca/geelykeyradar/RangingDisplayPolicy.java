package com.luca.geelykeyradar;

import java.util.Locale;

/** Android 16 实时测距的纯 Java 安全与展示策略，便于无真机回归边界。 */
final class RangingDisplayPolicy {
    static final long STALE_MS = 3000L;
    static final double MAX_BAR_METERS = 10.0;
    static final long SAME_ADDRESS_COOLDOWN_MS = 120_000L;
    static final long FAILURE_COOLDOWN_MS = 300_000L;
    static final long STOP_SETTLE_MS = 2_000L;

    static final class Input {
        boolean active;
        boolean available = true;
        String status = "";
        double distanceMeters = Double.NaN;
        int rssi = Integer.MIN_VALUE;
        int confidence = 1;
        String technology = "";
        long updatedAtMonoMs;
        long nowMonoMs;
    }

    static final class Result {
        final String distanceText;
        final String detail;
        final int progress;
        final boolean stale;

        private Result(String distanceText, String detail, int progress, boolean stale) {
            this.distanceText = distanceText;
            this.detail = detail;
            this.progress = progress;
            this.stale = stale;
        }
    }

    private RangingDisplayPolicy() {
    }

    static Result evaluate(Input input) {
        Input value = input == null ? new Input() : input;
        long ageMs = value.updatedAtMonoMs <= 0L ? -1L
                : Math.max(0L, value.nowMonoMs - value.updatedAtMonoMs);
        boolean stale = value.updatedAtMonoMs > 0L && ageMs > STALE_MS;
        boolean validDistance = Double.isFinite(value.distanceMeters) && value.distanceMeters >= 0.0;
        String distance = validDistance
                ? (value.distanceMeters >= 100.0 ? ">99 m"
                : String.format(Locale.ROOT, "%.1f m", value.distanceMeters))
                : "--";
        int progress = validDistance
                ? (int) Math.round(Math.max(0.0, Math.min(1.0,
                1.0 - Math.min(value.distanceMeters, MAX_BAR_METERS) / MAX_BAR_METERS)) * 1000.0)
                : 0;

        StringBuilder detail = new StringBuilder();
        if (!value.available) {
            detail.append(value.status == null || value.status.isEmpty()
                    ? "本机未提供 android.ranging" : value.status);
        } else if (!value.active && value.updatedAtMonoMs <= 0L) {
            detail.append(value.status == null || value.status.isEmpty()
                    ? "尚未开始实时测距" : value.status);
        } else {
            detail.append("RSSI ")
                    .append(value.rssi == Integer.MIN_VALUE ? "--" : value.rssi + " dBm")
                    .append(" · 置信度 ").append(confidenceLabel(value.confidence));
            if (value.technology != null && !value.technology.isEmpty()) {
                detail.append(" · ").append(value.technology);
            }
            if (ageMs >= 0L) {
                detail.append(" · 更新 ").append(String.format(Locale.ROOT, "%.1f", ageMs / 1000.0))
                        .append(" 秒前");
            } else {
                detail.append(" · 等待首个结果");
            }
            if (stale) detail.append(" · 已过期");
        }
        return new Result(distance, detail.toString(), progress, stale);
    }

    /** vivo/OriginOS 的 RangingServiceHandler 会因重复注册直接崩溃 system_server。 */
    static boolean isOemBlocked(String manufacturer, String brand, String model) {
        return containsIgnoreCase(manufacturer, "vivo")
                || containsIgnoreCase(brand, "vivo")
                || containsIgnoreCase(manufacturer, "iqoo")
                || containsIgnoreCase(brand, "iqoo")
                || containsIgnoreCase(model, "V2426");
    }

    static String platformBlockedReason(String manufacturer, String brand, String model) {
        if (!isOemBlocked(manufacturer, brand, model)) return "";
        return "此 vivo/OriginOS 的系统测距服务存在重启风险，已禁用实验测距";
    }

    /** 任何启动、停止后都要等待系统把地址从注册表清理掉，避免 already registered。 */
    static boolean canStart(SessionGate gate, String address, long nowMonoMs) {
        if (gate == null || address == null || address.isEmpty()) return false;
        String normalized = address.toUpperCase(Locale.ROOT);
        long idleMs = nowMonoMs - gate.lastStopMonoMs;
        if (gate.lastStopMonoMs > 0L && idleMs < STOP_SETTLE_MS) return false;
        if (gate.failureMonoMs > 0L && nowMonoMs - gate.failureMonoMs < FAILURE_COOLDOWN_MS) return false;
        if (normalized.equals(gate.lastAddress)
                && gate.lastStartMonoMs > 0L
                && nowMonoMs - gate.lastStartMonoMs < SAME_ADDRESS_COOLDOWN_MS) {
            return false;
        }
        return true;
    }

    static String startBlockedReason(SessionGate gate, String address, long nowMonoMs) {
        if (gate == null || address == null || address.isEmpty()) return "车辆蓝牙地址无效";
        String normalized = address.toUpperCase(Locale.ROOT);
        long idleMs = nowMonoMs - gate.lastStopMonoMs;
        if (gate.lastStopMonoMs > 0L && idleMs < STOP_SETTLE_MS) {
            return "上一次测距尚未完成系统清理，请稍后重试";
        }
        if (gate.failureMonoMs > 0L && nowMonoMs - gate.failureMonoMs < FAILURE_COOLDOWN_MS) {
            long seconds = Math.max(1L, (FAILURE_COOLDOWN_MS - (nowMonoMs - gate.failureMonoMs) + 999L) / 1000L);
            return "系统测距启动失败，已冷却 " + seconds + " 秒以避免系统服务重启";
        }
        if (normalized.equals(gate.lastAddress)
                && gate.lastStartMonoMs > 0L
                && nowMonoMs - gate.lastStartMonoMs < SAME_ADDRESS_COOLDOWN_MS) {
            long seconds = Math.max(1L, (SAME_ADDRESS_COOLDOWN_MS
                    - (nowMonoMs - gate.lastStartMonoMs) + 999L) / 1000L);
            return "同一车辆地址已注册过测距，需等待 " + seconds + " 秒再试";
        }
        return "";
    }

    static final class SessionGate {
        String lastAddress = "";
        long lastStartMonoMs;
        long lastStopMonoMs;
        long failureMonoMs;

        void recordStart(String address, long nowMonoMs) {
            lastAddress = address == null ? "" : address.toUpperCase(Locale.ROOT);
            lastStartMonoMs = nowMonoMs;
            failureMonoMs = 0L;
        }

        void recordStop(long nowMonoMs) {
            lastStopMonoMs = nowMonoMs;
        }

        void recordFailure(long nowMonoMs) {
            failureMonoMs = nowMonoMs;
        }
    }

    private static boolean containsIgnoreCase(String value, String token) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(token);
    }

    static String confidenceLabel(int confidence) {
        switch (confidence) {
            case 2: return "高";
            case 1: return "中";
            case 0: return "低";
            default: return "未知";
        }
    }

    static String technologyLabel(int technology) {
        switch (technology) {
            case 1: return "BLE CS";
            case 3: return "BLE RSSI";
            case 0: return "UWB";
            case 2: return "Wi-Fi NAN-RTT";
            case 4: return "Wi-Fi STA-RTT";
            default: return "技术" + technology;
        }
    }
}
