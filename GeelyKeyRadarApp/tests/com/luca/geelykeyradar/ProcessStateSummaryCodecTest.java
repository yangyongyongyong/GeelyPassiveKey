package com.luca.geelykeyradar;

import java.nio.charset.StandardCharsets;

/** 进程死亡前 128 字节状态摘要的往返、截断和容错。 */
public final class ProcessStateSummaryCodecTest {
    public static void main(String[] args) {
        roundTripAndDisplay();
        truncatesToPublicLimit();
        rejectsMalformedWithoutThrowing();
        emptyStateProducesNoPayload();
        stageAgeAtExitUsesExitWallTime();
        System.out.println("ProcessStateSummaryCodecTest passed");
    }

    private static void roundTripAndDisplay() {
        ProcessStateSummaryCodec.State state = new ProcessStateSummaryCodec.State(
                "GATT_CONNECTED", 12_345L, 1_700_000_000_000L, "attempt=3");
        byte[] encoded = ProcessStateSummaryCodec.encode(state);
        ProcessStateSummaryCodec.State decoded = ProcessStateSummaryCodec.decode(encoded);
        check("GATT_CONNECTED".equals(decoded.stage), "阶段应往返");
        check(decoded.monoMs == 12_345L && decoded.wallMs == 1_700_000_000_000L,
                "单调时钟与墙钟应往返");
        check("attempt=3".equals(decoded.detail), "说明应往返");
        String display = ProcessStateSummaryCodec.display(decoded, 13_000L);
        check(display.contains("age_ms=655") && display.contains("stage=GATT_CONNECTED"),
                "展示应包含阶段和相对年龄");
    }

    private static void truncatesToPublicLimit() {
        ProcessStateSummaryCodec.State state = new ProcessStateSummaryCodec.State(
                "UNLOCK_REQUESTED", 9_999_999L, 1_700_000_000_000L,
                "这是一个很长的中文说明，用来确认编码不会超过系统规定的128字节上限");
        byte[] encoded = ProcessStateSummaryCodec.encode(state);
        check(encoded.length <= ProcessStateSummaryCodec.MAX_BYTES,
                "编码不得超过128字节");
        ProcessStateSummaryCodec.State decoded = ProcessStateSummaryCodec.decode(encoded);
        check("UNLOCK_REQUESTED".equals(decoded.stage), "截断不得破坏阶段字段");
        check(decoded.monoMs == 9_999_999L, "截断不得破坏单调时钟");
    }

    private static void rejectsMalformedWithoutThrowing() {
        check(ProcessStateSummaryCodec.decode("bad".getBytes(StandardCharsets.UTF_8)).isEmpty(),
                "非法版本应返回空状态");
        check(ProcessStateSummaryCodec.decode(new byte[]{1, 2, 3}).isEmpty(),
                "任意字节不得抛异常");
    }

    private static void emptyStateProducesNoPayload() {
        check(ProcessStateSummaryCodec.encode(ProcessStateSummaryCodec.State.empty()).length == 0,
                "空状态不写系统摘要");
    }

    private static void stageAgeAtExitUsesExitWallTime() {
        ProcessStateSummaryCodec.State state = new ProcessStateSummaryCodec.State(
                "ADV_CALLBACK", 10_000L, 1_700_000_000_000L, "rssi=-68");
        check(ProcessStateSummaryCodec.stageAgeAtExitMs(state, 1_700_000_045_000L) == 45_000L,
                "死亡前阶段停留时长必须按退出墙钟时间计算");
        check(ProcessStateSummaryCodec.stageAgeAtExitMs(state, 1_699_999_000_000L) == -1L,
                "时钟回拨或异常时间应返回 -1");
        check(ProcessStateSummaryCodec.stageAgeAtExitMs(state, 1_700_200_000_000L) == -1L,
                "跨天陈旧状态应返回 -1");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
