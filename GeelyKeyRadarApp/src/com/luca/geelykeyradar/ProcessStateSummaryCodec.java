package com.luca.geelykeyradar;

import java.nio.charset.StandardCharsets;

/**
 * ApplicationExitInfo.getProcessStateSummary() 的 128 字节以内编码（纯 Java）。
 *
 * 格式：v1|stage|mono_ms|wall_ms|detail
 * mono_ms 来自 elapsedRealtime，可在同一开机周期内跨进程比较；重启后由调用方
 * 结合 wall_ms 判断是否可信。detail 只允许脱敏短说明。
 */
final class ProcessStateSummaryCodec {
    static final int MAX_BYTES = 128;
    private static final String VERSION = "v1";

    static final class State {
        final String stage;
        final long monoMs;
        final long wallMs;
        final String detail;

        State(String stage, long monoMs, long wallMs, String detail) {
            this.stage = clean(stage, 24, "UNKNOWN");
            this.monoMs = Math.max(0L, monoMs);
            this.wallMs = Math.max(0L, wallMs);
            this.detail = clean(detail, 64, "");
        }

        static State empty() {
            return new State("", 0L, 0L, "");
        }

        boolean isEmpty() {
            return stage.isEmpty() || monoMs <= 0L;
        }
    }

    private ProcessStateSummaryCodec() {
    }

    static byte[] encode(State state) {
        State value = state == null ? State.empty() : state;
        if (value.isEmpty()) return new byte[0];
        String base = VERSION + "|" + value.stage + "|" + value.monoMs + "|"
                + value.wallMs + "|";
        String detail = value.detail;
        while (!detail.isEmpty()
                && (base + detail).getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            detail = detail.substring(0, detail.length() - 1);
        }
        byte[] encoded = (base + detail).getBytes(StandardCharsets.UTF_8);
        if (encoded.length <= MAX_BYTES) return encoded;
        return new String(encoded, 0, MAX_BYTES, StandardCharsets.UTF_8)
                .getBytes(StandardCharsets.UTF_8);
    }

    static State decode(byte[] raw) {
        if (raw == null || raw.length == 0) return State.empty();
        String text = new String(raw, StandardCharsets.UTF_8);
        String[] parts = text.split("\\|", 5);
        if (parts.length < 4 || !VERSION.equals(parts[0])) return State.empty();
        long mono = parseLong(parts[2]);
        long wall = parseLong(parts[3]);
        String detail = parts.length >= 5 ? parts[4] : "";
        return new State(parts[1], mono, wall, detail);
    }

    /** 计算进程死亡时刻距最后一次阶段写入的真实停留时长；跨重启或时钟回拨时返回 -1。 */
    static long stageAgeAtExitMs(State state, long exitWallMs) {
        if (state == null || state.isEmpty() || state.wallMs <= 0L || exitWallMs < state.wallMs) {
            return -1L;
        }
        long age = exitWallMs - state.wallMs;
        return age <= 24L * 60L * 60L * 1000L ? age : -1L;
    }

    /** 界面/日志用：阶段、相对现在多久、墙钟时间和短说明。 */
    static String display(State state, long nowMonoMs) {
        if (state == null || state.isEmpty()) return "none";
        long ageMs = nowMonoMs >= state.monoMs ? nowMonoMs - state.monoMs : -1L;
        return "stage=" + state.stage + " age_ms=" + ageMs
                + " mono_ms=" + state.monoMs + " wall_ms=" + state.wallMs
                + (state.detail.isEmpty() ? "" : " detail=" + state.detail);
    }

    private static long parseLong(String value) {
        try {
            return Math.max(0L, Long.parseLong(value));
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static String clean(String value, int max, String fallback) {
        if (value == null) return fallback;
        String cleaned = value.replace('|', '/').replace('\n', ' ').replace('\r', ' ').trim();
        if (cleaned.isEmpty()) return fallback;
        return cleaned.length() <= max ? cleaned : cleaned.substring(0, max);
    }
}
