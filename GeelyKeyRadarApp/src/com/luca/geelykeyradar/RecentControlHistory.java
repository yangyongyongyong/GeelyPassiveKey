package com.luca.geelykeyradar;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** 首页最近三次解闭锁指令的有界纯 Java 模型，持久化格式与界面格式共用同一份实现。 */
final class RecentControlHistory {
    static final int MAX_ENTRIES = 3;
    static final int UNKNOWN_RSSI = -127;
    private static final String LINE_SEPARATOR = "\n";
    private static final String FIELD_SEPARATOR = ",";

    enum Action {
        UNLOCK("解锁"),
        LOCK("上锁");

        final String displayLabel;

        Action(String displayLabel) {
            this.displayLabel = displayLabel;
        }
    }

    enum Trigger {
        AUTO("自动"),
        MANUAL("手动");

        final String displayLabel;

        Trigger(String displayLabel) {
            this.displayLabel = displayLabel;
        }
    }

    static final class Entry {
        final Action action;
        final Trigger trigger;
        final long occurredAtMs;

        Entry(Action action, Trigger trigger, long occurredAtMs) {
            this.action = action;
            this.trigger = trigger;
            this.occurredAtMs = occurredAtMs;
        }
    }

    /** 最近一次解锁对应的“首包发现 + 解锁发送”时间与信号强度快照。 */
    static final class UnlockTelemetry {
        final long firstPacketWallMs;
        final int firstPacketRssi;
        final long unlockWallMs;
        final int unlockRssi;
        final Trigger trigger;

        UnlockTelemetry(long firstPacketWallMs, int firstPacketRssi,
                        long unlockWallMs, int unlockRssi, Trigger trigger) {
            this.firstPacketWallMs = firstPacketWallMs;
            this.firstPacketRssi = firstPacketRssi;
            this.unlockWallMs = unlockWallMs;
            this.unlockRssi = unlockRssi;
            this.trigger = trigger == null ? Trigger.AUTO : trigger;
        }

        String encode() {
            return firstPacketWallMs + FIELD_SEPARATOR
                    + firstPacketRssi + FIELD_SEPARATOR
                    + unlockWallMs + FIELD_SEPARATOR
                    + unlockRssi + FIELD_SEPARATOR
                    + trigger.name();
        }

        static UnlockTelemetry decode(String raw) {
            if (raw == null || raw.trim().isEmpty()) return null;
            String[] fields = raw.trim().split(",", -1);
            if (fields.length != 5) return null;
            try {
                long firstMs = Long.parseLong(fields[0]);
                int firstRssi = Integer.parseInt(fields[1]);
                long unlockMs = Long.parseLong(fields[2]);
                int unlockRssi = Integer.parseInt(fields[3]);
                Trigger trigger = Trigger.valueOf(fields[4]);
                if (unlockMs <= 0L) return null;
                return new UnlockTelemetry(Math.max(0L, firstMs), firstRssi, unlockMs, unlockRssi, trigger);
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
    }

    private final ArrayDeque<Entry> entries = new ArrayDeque<>();

    /** 最新记录始终在第一条，超过三条立即淘汰最旧记录。 */
    synchronized void record(Action action, Trigger trigger, long occurredAtMs) {
        if (action == null || trigger == null || occurredAtMs <= 0L) return;
        entries.addFirst(new Entry(action, trigger, occurredAtMs));
        List<Entry> ordered = new ArrayList<>(entries);
        ordered.sort((left, right) -> Long.compare(right.occurredAtMs, left.occurredAtMs));
        entries.clear();
        entries.addAll(ordered);
        while (entries.size() > MAX_ENTRIES) entries.removeLast();
    }

    /** 返回从新到旧的只读快照，界面无法意外修改持久化状态。 */
    synchronized List<Entry> snapshot() {
        return Collections.unmodifiableList(new ArrayList<>(entries));
    }

    /** 使用固定三字段格式保存，升级时可忽略损坏行而不是清空全部历史。 */
    synchronized String encode() {
        StringBuilder encoded = new StringBuilder();
        for (Entry entry : entries) {
            if (encoded.length() > 0) encoded.append(LINE_SEPARATOR);
            encoded.append(entry.action.name()).append(FIELD_SEPARATOR)
                    .append(entry.trigger.name()).append(FIELD_SEPARATOR)
                    .append(entry.occurredAtMs);
        }
        return encoded.toString();
    }

    /** 解码时严格验证枚举和时间，损坏或未来版本字段不会影响其余有效记录。 */
    static RecentControlHistory decode(String encoded) {
        RecentControlHistory history = new RecentControlHistory();
        if (encoded == null || encoded.trim().isEmpty()) return history;
        String[] lines = encoded.split("\\n");
        for (int index = 0; index < lines.length && history.size() < MAX_ENTRIES; index++) {
            String[] fields = lines[index].trim().split(",", -1);
            if (fields.length != 3) continue;
            try {
                Action action = Action.valueOf(fields[0]);
                Trigger trigger = Trigger.valueOf(fields[1]);
                long occurredAtMs = Long.parseLong(fields[2]);
                if (occurredAtMs > 0L) history.appendDecoded(new Entry(action, trigger, occurredAtMs));
            } catch (IllegalArgumentException ignored) {
                // 单条异常记录不能抹掉其余可展示历史。
            }
        }
        return history;
    }

    /** 首页按“动作 · 时间 · 触发方式”显示，最新记录在最上方。 */
    static String formatForDisplay(List<Entry> entries, long referenceWallMs, TimeZone timeZone) {
        if (entries == null || entries.isEmpty()) return "暂无解闭锁记录";
        TimeZone safeZone = timeZone == null ? TimeZone.getDefault() : timeZone;
        StringBuilder text = new StringBuilder();
        for (Entry entry : entries) {
            if (entry == null) continue;
            if (text.length() > 0) text.append('\n');
            text.append(entry.action.displayLabel)
                    .append(" · ")
                    .append(formatTimestamp(entry.occurredAtMs, referenceWallMs, safeZone))
                    .append(" · ")
                    .append(entry.trigger.displayLabel);
        }
        return text.length() == 0 ? "暂无解闭锁记录" : text.toString();
    }

    /**
     * 首页展示本次首包发现与本次解锁的时间点和信号强度；
     * 若新一轮接近已发现首包但尚未解锁，则优先实时展示本轮首包并提示等待解锁。
     */
    static String formatUnlockTelemetryDisplay(UnlockTelemetry persisted, long liveFirstPacketWallMs,
                                               int liveFirstPacketRssi, long referenceWallMs,
                                               TimeZone timeZone) {
        TimeZone safeZone = timeZone == null ? TimeZone.getDefault() : timeZone;
        boolean liveInProgress = liveFirstPacketWallMs > 0L
                && (persisted == null || liveFirstPacketWallMs > persisted.unlockWallMs);
        if (liveInProgress) {
            String firstLine = "本次首包发现：" + formatTimestamp(liveFirstPacketWallMs, referenceWallMs, safeZone)
                    + " · " + formatRssi(liveFirstPacketRssi);
            String unlockLine = persisted == null
                    ? "本次解锁：等待触发"
                    : "本次解锁：等待触发（上次 "
                    + formatTimestamp(persisted.unlockWallMs, referenceWallMs, safeZone)
                    + " · " + formatRssi(persisted.unlockRssi) + "）";
            return firstLine + "\n" + unlockLine;
        }
        if (persisted == null) {
            return "本次首包发现：暂无记录\n本次解锁：暂无记录";
        }
        String firstLine = persisted.firstPacketWallMs > 0L
                ? "本次首包发现：" + formatTimestamp(persisted.firstPacketWallMs, referenceWallMs, safeZone)
                + " · " + formatRssi(persisted.firstPacketRssi)
                : "本次首包发现：无（" + persisted.trigger.displayLabel + "触发）";
        StringBuilder unlockLine = new StringBuilder("本次解锁：")
                .append(formatTimestamp(persisted.unlockWallMs, referenceWallMs, safeZone))
                .append(" · ")
                .append(formatRssi(persisted.unlockRssi))
                .append(" · ")
                .append(persisted.trigger.displayLabel);
        if (persisted.firstPacketWallMs > 0L && persisted.unlockWallMs >= persisted.firstPacketWallMs) {
            long elapsedMs = persisted.unlockWallMs - persisted.firstPacketWallMs;
            if (elapsedMs <= 120_000L) {
                unlockLine.append(String.format(Locale.ROOT, " · 耗时 %.1fs", elapsedMs / 1000.0));
            }
        }
        return firstLine + "\n" + unlockLine;
    }

    private static String formatRssi(int rssi) {
        return rssi > -105 && rssi < 0 ? rssi + " dBm" : "无信号";
    }

    private synchronized void appendDecoded(Entry entry) {
        if (entries.size() >= MAX_ENTRIES) return;
        entries.addLast(entry);
    }

    private synchronized int size() {
        return entries.size();
    }

    private static String formatTimestamp(long occurredAtMs, long referenceWallMs, TimeZone timeZone) {
        boolean sameYear = year(occurredAtMs, timeZone) == year(referenceWallMs, timeZone);
        String pattern = sameYear ? "MM-dd HH:mm:ss" : "yyyy-MM-dd HH:mm:ss";
        SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.ROOT);
        format.setTimeZone(timeZone);
        return format.format(new Date(occurredAtMs));
    }

    private static int year(long wallMs, TimeZone timeZone) {
        java.util.Calendar calendar = java.util.Calendar.getInstance(timeZone, Locale.ROOT);
        calendar.setTimeInMillis(wallMs);
        return calendar.get(java.util.Calendar.YEAR);
    }
}
