package com.luca.geelykeyradar;

import java.util.Locale;

/**
 * Android 后台限制的统一解释（纯 Java）。
 *
 * 电池白名单只是其中一项；应用待机分组、系统后台限制、Low Power Standby
 * 和省电/Doze 都可能让前台服务之外的蓝牙回调被冻结。
 */
final class BackgroundRestrictionPolicy {
    static final int BUCKET_UNKNOWN = -1;
    static final int BUCKET_EXEMPTED = 5;
    static final int BUCKET_ACTIVE = 10;
    static final int BUCKET_WORKING_SET = 20;
    static final int BUCKET_FREQUENT = 30;
    static final int BUCKET_RARE = 40;
    static final int BUCKET_RESTRICTED = 45;
    static final int BUCKET_NEVER = 50;

    enum Level {
        READY,
        MANUAL,
        ACTION_REQUIRED
    }

    static final class Input {
        boolean batteryWhitelisted;
        int appStandbyBucket = BUCKET_WORKING_SET;
        boolean backgroundRestricted;
        boolean lowPowerStandbyEnabled;
        boolean lowPowerStandbyExempt = true;
        boolean powerSaveMode;
        boolean deviceIdleMode;
    }

    static final class Result {
        final Level level;
        final String headline;
        final String detail;
        final String shortLine;

        private Result(Level level, String headline, String detail, String shortLine) {
            this.level = level;
            this.headline = headline == null ? "" : headline;
            this.detail = detail == null ? "" : detail;
            this.shortLine = shortLine == null ? "" : shortLine;
        }

        boolean needsAction() {
            return level == Level.ACTION_REQUIRED;
        }

        boolean needsManualCheck() {
            return level == Level.MANUAL;
        }
    }

    private BackgroundRestrictionPolicy() {
    }

    static Result evaluate(Input input) {
        Input value = input == null ? new Input() : input;
        Level level;
        if (!value.batteryWhitelisted || value.backgroundRestricted
                || (value.lowPowerStandbyEnabled && !value.lowPowerStandbyExempt)
                || value.appStandbyBucket >= BUCKET_RESTRICTED) {
            level = Level.ACTION_REQUIRED;
        } else if (value.appStandbyBucket == BUCKET_RARE
                || value.powerSaveMode || value.deviceIdleMode) {
            level = Level.MANUAL;
        } else {
            level = Level.READY;
        }

        String headline;
        if (level == Level.ACTION_REQUIRED) {
            headline = "后台限制需要处理";
        } else if (level == Level.MANUAL) {
            headline = "后台限制建议确认";
        } else {
            headline = "后台限制正常";
        }

        String lps = !value.lowPowerStandbyEnabled
                ? "未启用"
                : (value.lowPowerStandbyExempt ? "已启用 · 已豁免" : "已启用 · 未豁免");
        String detail = "电池白名单：" + yesNo(value.batteryWhitelisted)
                + "\n应用待机分组：" + bucketLabel(value.appStandbyBucket)
                + "\n系统后台限制：" + (value.backgroundRestricted ? "已限制" : "未限制")
                + "\nLow Power Standby：" + lps
                + "\n省电模式：" + (value.powerSaveMode ? "开" : "关")
                + " · Doze：" + (value.deviceIdleMode ? "是" : "否");
        String shortLine = "后台：" + bucketShort(value.appStandbyBucket)
                + (value.backgroundRestricted ? " · 已限制" : "")
                + (value.lowPowerStandbyEnabled
                ? (value.lowPowerStandbyExempt ? " · LPS豁免" : " · LPS未豁免") : "")
                + (value.batteryWhitelisted ? "" : " · 无电池白名单");
        return new Result(level, headline, detail, shortLine);
    }

    static String bucketLabel(int bucket) {
        switch (bucket) {
            case BUCKET_EXEMPTED: return "已豁免 (5)";
            case BUCKET_ACTIVE: return "活跃 (10)";
            case BUCKET_WORKING_SET: return "工作集 (20)";
            case BUCKET_FREQUENT: return "常用 (30)";
            case BUCKET_RARE: return "稀少 (40)";
            case BUCKET_RESTRICTED: return "受限 (45)";
            case BUCKET_NEVER: return "从未使用 (50)";
            case BUCKET_UNKNOWN:
            default: return "未知 (" + bucket + ")";
        }
    }

    private static String bucketShort(int bucket) {
        switch (bucket) {
            case BUCKET_EXEMPTED: return "豁免";
            case BUCKET_ACTIVE: return "活跃";
            case BUCKET_WORKING_SET: return "工作集";
            case BUCKET_FREQUENT: return "常用";
            case BUCKET_RARE: return "稀少";
            case BUCKET_RESTRICTED: return "受限";
            case BUCKET_NEVER: return "从未使用";
            default: return String.format(Locale.ROOT, "未知%d", bucket);
        }
    }

    private static String yesNo(boolean value) {
        return value ? "是" : "否";
    }
}
