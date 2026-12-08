package com.luca.geelykeyradar;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 单次无感解锁链路的分阶段单调时钟记录（纯 Java）。
 *
 * 起点使用 ScanResult 的真实采集时间，后续阶段使用 elapsedRealtimeNanos，
 * 因此能区分“广播本来就晚到”和“收到后 App/系统处理慢”。只保存阶段码、
 * 相对耗时和脱敏短说明，不保存 MAC、VIN、账号或钥匙数据。
 */
final class UnlockTrace {
    static final long SESSION_TIMEOUT_MS = 60_000L;
    private static final int MAX_DETAIL_CHARS = 48;

    enum Stage {
        ADV_CALLBACK("ADV"),
        ADV_SYSTEM("SYS_ADV"),
        TARGET_ACCEPTED("TARGET"),
        WAKE_REQUEST("WAKE"),
        GATT_CONNECT("GATT_CONNECT"),
        GATT_CONNECTED("GATT_OK"),
        SERVICES_DISCOVERED("SVC"),
        NOTIFY_READY("NOTIFY"),
        AUTH_CMD5("CMD5"),
        OFFICIAL_CONNECTED("OFFICIAL"),
        RSSI_ACCEPTED("RSSI"),
        UNLOCK_REQUESTED("UNLOCK_REQ"),
        CONTROL_SENT("SENT");

        final String code;

        Stage(String code) {
            this.code = code;
        }
    }

    private final LinkedHashMap<Stage, Mark> marks = new LinkedHashMap<>();
    private long startedNanos;
    private long lastNanos;
    private String source = "";
    private String targetId = "none";
    private int sessions;

    private static final class Mark {
        final long atNanos;
        final String detail;

        Mark(long atNanos, String detail) {
            this.atNanos = atNanos;
            this.detail = detail == null ? "" : detail;
        }
    }

    /** 新链路起点；同目标的新会话也应显式 reset 后再 begin。 */
    void begin(long nowNanos, String source, String targetId) {
        marks.clear();
        startedNanos = Math.max(1L, nowNanos);
        lastNanos = startedNanos;
        this.source = cleanToken(source, 16, "UNKNOWN");
        this.targetId = cleanToken(targetId, 24, "none");
        sessions++;
    }

    boolean isActive(long nowNanos) {
        return startedNanos > 0L && nowNanos >= startedNanos
                && (nowNanos - startedNanos) <= SESSION_TIMEOUT_MS * 1_000_000L;
    }

    long startedNanos() {
        return startedNanos;
    }

    String targetId() {
        return targetId;
    }

    /** 同一阶段只保留第一次；乱序或超时样本直接忽略，避免生成负耗时。 */
    boolean mark(Stage stage, long nowNanos, String detail) {
        if (stage == null || nowNanos <= 0L) return false;
        if (startedNanos == 0L || !isActive(nowNanos)) return false;
        if (nowNanos < lastNanos) return false;
        if (marks.containsKey(stage)) return false;
        marks.put(stage, new Mark(nowNanos, cleanDetail(detail)));
        lastNanos = nowNanos;
        return true;
    }

    void reset() {
        marks.clear();
        startedNanos = 0L;
        lastNanos = 0L;
        source = "";
        targetId = "none";
    }

    int markCount() {
        return marks.size();
    }

    /** 稳定单行：session/source/target + 每阶段相对上一阶段与总耗时。 */
    String diagnostic() {
        if (startedNanos == 0L || marks.isEmpty()) return "inactive";
        StringBuilder result = new StringBuilder();
        result.append("session=").append(sessions)
                .append(" source=").append(source)
                .append(" target_id=").append(targetId);
        long previous = startedNanos;
        for (Map.Entry<Stage, Mark> entry : marks.entrySet()) {
            Mark mark = entry.getValue();
            long totalMs = Math.max(0L, (mark.atNanos - startedNanos) / 1_000_000L);
            long deltaMs = Math.max(0L, (mark.atNanos - previous) / 1_000_000L);
            result.append(' ').append(entry.getKey().code).append('@').append(totalMs)
                    .append("ms(+").append(deltaMs).append("ms)");
            if (!mark.detail.isEmpty()) result.append('[').append(mark.detail).append(']');
            previous = mark.atNanos;
        }
        result.append(" total_ms=").append(Math.max(0L,
                (lastNanos - startedNanos) / 1_000_000L));
        return result.toString();
    }

    /** 界面卡片使用的短版本，只保留阶段与总耗时。 */
    String compact() {
        if (startedNanos == 0L || marks.isEmpty()) return "尚无本车链路";
        StringBuilder result = new StringBuilder();
        for (Map.Entry<Stage, Mark> entry : marks.entrySet()) {
            if (result.length() > 0) result.append(" → ");
            result.append(entry.getKey().code).append(' ')
                    .append(Math.max(0L, (entry.getValue().atNanos - startedNanos) / 1_000_000L))
                    .append("ms");
        }
        result.append(" · 总计 ").append(Math.max(0L,
                (lastNanos - startedNanos) / 1_000_000L)).append("ms");
        return result.toString();
    }

    private static String cleanToken(String value, int max, String fallback) {
        if (value == null) return fallback;
        String cleaned = value.trim().replaceAll("[^A-Za-z0-9_.-]", "_");
        if (cleaned.isEmpty()) return fallback;
        return cleaned.length() <= max ? cleaned : cleaned.substring(0, max);
    }

    private static String cleanDetail(String detail) {
        if (detail == null) return "";
        String cleaned = detail.replace('\n', ' ').replace('\r', ' ').trim();
        if (cleaned.length() > MAX_DETAIL_CHARS) {
            cleaned = cleaned.substring(0, MAX_DETAIL_CHARS) + "…";
        }
        return cleaned;
    }
}
