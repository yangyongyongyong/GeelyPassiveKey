package com.luca.geelykeyradar;

import java.util.Locale;

/** Android 16 实时测距结果的纯 Java 展示策略，便于在无真机时回归边界。 */
final class RangingDisplayPolicy {
    static final long STALE_MS = 3000L;
    static final double MAX_BAR_METERS = 10.0;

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
