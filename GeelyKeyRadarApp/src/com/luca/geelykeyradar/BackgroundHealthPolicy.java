package com.luca.geelykeyradar;

import java.util.Locale;

/**
 * 后台冻结/长调度停顿判定（纯 Java）。
 *
 * 只有服务本应运行、蓝牙可用、扫描仍声称运行，且 Handler 心跳出现分钟级空档时
 * 才认定为系统冻结。用户关闭总开关、主动杀后台、蓝牙关闭或官方连接态都不告警。
 */
final class BackgroundHealthPolicy {
    static final long FREEZE_GAP_MS = 120_000L;
    static final long MIN_SCAN_UPTIME_MS = 30_000L;
    static final long PROCESS_FREEZE_MAX_AGE_MS = 24L * 60L * 60L * 1000L;
    static final long HEALTHY_RECOVERY_CLEAR_UPTIME_MS = 30L * 60L * 1000L;
    static final int ANDROID_REASON_FREEZER = 14;

    enum Kind {
        NONE,
        TICK_GAP_FREEZE,
        PROCESS_FREEZER,
        PROCESS_OPPO_KILL
    }

    static final class Input {
        boolean serviceEnabled = true;
        boolean bluetoothOn = true;
        boolean scanning = true;
        boolean officialConnected;
        boolean userStopped;
        boolean previousSystemFreeze;
        long previousExitAtWallMs;
        int previousExitReasonCode = -1;
        String manufacturer = "";
        String brand = "";
        long nowWallMs;
        long tickGapMs;
        long bleCallbackAgeMs = -1L;
        long scanUptimeMs;
        String previousExitDescription = "";
        String previousExitStage = "";
        long previousExitStageAgeMs = -1L;
    }

    static final class Snapshot {
        final Kind kind;
        final String title;
        final String detail;

        private Snapshot(Kind kind, String title, String detail) {
            this.kind = kind;
            this.title = title == null ? "" : title;
            this.detail = detail == null ? "" : detail;
        }

        boolean isAnomaly() {
            return kind != Kind.NONE;
        }
    }

    static Snapshot none() {
        return new Snapshot(Kind.NONE, "", "");
    }

    private BackgroundHealthPolicy() {
    }

    /** 用户主动停止或服务总开关关闭不属于系统异常。 */
    static Snapshot evaluate(Input in) {
        Input value = in == null ? new Input() : in;
        if (!value.serviceEnabled || value.userStopped) return none();
        if (!value.bluetoothOn) return none();

        // 冻结恢复后的首个tick可能已来不及保持scanning=true；只要扫描会话此前已稳定运行，
        // 且本次tick与BLE回调同时长时间停更，仍保留同一冻结证据。
        boolean scanWasExpected = value.scanUptimeMs >= MIN_SCAN_UPTIME_MS
                && (value.scanning || value.tickGapMs >= FREEZE_GAP_MS);
        // 冻结恢复后的首个 tick 可能先看到 isScanning=false；长间隔本身已证明调度中断，
        // 但必须同时要求 BLE 回调与节拍一样久未更新，避免单看 Handler 延迟误报。
        boolean callbacksStalledToo = value.bleCallbackAgeMs < 0L
                || value.bleCallbackAgeMs >= value.tickGapMs;
        if (scanWasExpected && !value.officialConnected
                && value.tickGapMs >= FREEZE_GAP_MS && callbacksStalledToo) {
            return new Snapshot(Kind.TICK_GAP_FREEZE, "后台服务异常",
                    "系统曾将本应用暂停约 " + duration(value.tickGapMs)
                            + "，期间定时检查和蓝牙扫描同时停滞。请允许后台高耗电并锁定最近任务。");
        }

        // 本次进程已连续稳定扫描满 30 分钟后，历史退出记录不再长期霸占首页告警卡；
        // 同时不随 officialConnected 闪烁，避免每次断连重复生成假告警日志。
        boolean recentExit = value.previousExitAtWallMs > 0L
                && value.nowWallMs >= value.previousExitAtWallMs
                && value.nowWallMs - value.previousExitAtWallMs <= PROCESS_FREEZE_MAX_AGE_MS
                && value.scanUptimeMs < HEALTHY_RECOVERY_CLEAR_UPTIME_MS;
        // ColorOS 的 o-kill / 电池强停比通用 FREEZER 更具体，优先展示厂商原因与设置步骤。
        OppoBackgroundPolicy.ExitKind oppoKind = OppoBackgroundPolicy.isOppoFamily(
                value.manufacturer, value.brand)
                ? OppoBackgroundPolicy.classifyExit(value.previousExitReasonCode,
                        value.previousExitDescription)
                : OppoBackgroundPolicy.ExitKind.NONE;
        if (recentExit && oppoKind != OppoBackgroundPolicy.ExitKind.NONE) {
            return new Snapshot(Kind.PROCESS_OPPO_KILL,
                    OppoBackgroundPolicy.title(oppoKind),
                    OppoBackgroundPolicy.detail(oppoKind) + exitEvidence(value)
                            + " 请开启自启动、关联启动、允许后台活动，并锁定最近任务。");
        }
        if (value.previousSystemFreeze && recentExit) {
            return new Snapshot(Kind.PROCESS_FREEZER, "后台服务曾被系统冻结",
                    "系统退出记录为 REASON_FREEZER，上一次进程被系统冻结终止。"
                            + "请允许后台高耗电、自启动并锁定最近任务。" + exitEvidence(value));
        }
        return none();
    }

    /** 最近一次退出的阶段与系统说明，只用于解释原因，不参与是否告警。 */
    private static String exitEvidence(Input value) {
        StringBuilder detail = new StringBuilder();
        if (value.previousExitStage != null && !value.previousExitStage.isEmpty()) {
            detail.append(" 死亡前阶段：").append(value.previousExitStage);
            if (value.previousExitStageAgeMs >= 0L) {
                detail.append("（约 ").append(duration(value.previousExitStageAgeMs)).append("前）");
            }
            detail.append('。');
        }
        if (value.previousExitDescription != null && !value.previousExitDescription.isEmpty()) {
            detail.append(" 系统说明：").append(value.previousExitDescription);
        }
        return detail.toString();
    }

    /** Android ApplicationExitInfo.REASON_FREEZER 的公开值与旧 SDK 兼容判定。 */
    static boolean isSystemFreezer(int reasonCode) {
        return reasonCode == ANDROID_REASON_FREEZER;
    }

    /** 用户主动划掉/停止应用时，即使没有正常 SERVICE_END，也不得生成首页告警。 */
    static boolean isUserInitiatedExit(int reasonCode) {
        return reasonCode == 10 || reasonCode == 11;
    }

    /** 首页文案只保留到分钟，避免每 500ms 刷新造成无意义抖动。 */
    static String duration(long ms) {
        long totalSeconds = Math.max(0L, ms) / 1000L;
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        if (hours > 0L) {
            return String.format(Locale.ROOT, "%d 小时 %d 分", hours, minutes);
        }
        if (minutes > 0L) {
            return String.format(Locale.ROOT, "%d 分 %d 秒", minutes, seconds);
        }
        return seconds + " 秒";
    }
}
