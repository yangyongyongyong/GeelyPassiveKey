package com.luca.geelykeyradar;

import java.nio.charset.StandardCharsets;

/** 日活上报的每日去重、失败退避与隐私字段回归。 */
public final class DailyActivePolicyTest {
    public static void main(String[] args) {
        utcDayIsStableAndCrossesMidnight();
        sameDayAndRetryBackoffAreHonored();
        requestContainsOnlyMinimalAnonymousFields();
        rejectsMissingIdentityAndVersion();
        System.out.println("DailyActivePolicyTest passed");
    }

    private static void utcDayIsStableAndCrossesMidnight() {
        check(DailyActivePolicy.utcDay(0L).equals("1970-01-01"), "UTC 起点日期正确");
        check(DailyActivePolicy.utcDay(86_400_000L).equals("1970-01-02"), "跨UTC午夜应换日");
    }

    private static void sameDayAndRetryBackoffAreHonored() {
        // 固定在UTC正午附近，确保后续退避断言不会跨到第二天。
        long now = 1_798_200_000_000L;
        String today = DailyActivePolicy.utcDay(now);
        check(!DailyActivePolicy.shouldAttempt(today, now, now + 3_600_000L, 0),
                "当天已成功上报后不得重复请求");
        check(DailyActivePolicy.shouldAttempt("", now, now + 1L, 0),
                "首次或新日期应允许上报");
        check(!DailyActivePolicy.shouldAttempt("", now, now + DailyActivePolicy.RETRY_BASE_MS - 1L, 1),
                "失败后6小时内不应重试");
        check(DailyActivePolicy.shouldAttempt("", now, now + DailyActivePolicy.RETRY_BASE_MS, 1),
                "失败满6小时应允许重试");
        check(DailyActivePolicy.retryDelayMs(0) == 6L * 3_600_000L
                        && DailyActivePolicy.retryDelayMs(1) == 12L * 3_600_000L
                        && DailyActivePolicy.retryDelayMs(2) == 24L * 3_600_000L
                        && DailyActivePolicy.retryDelayMs(20) == 24L * 3_600_000L,
                "退避必须封顶24小时");
    }

    private static void requestContainsOnlyMinimalAnonymousFields() {
        String uid = LogUploadPolicy.deriveDeviceUid("daily-test-device");
        String json = DailyActivePolicy.buildRequestJson(
                "12345678-1234-1234-1234-123456789abc", uid,
                "4.6.28-min", 628, "16", "vivo", "V2426A", 1_800_000_000_000L);
        check(json.contains("\"schema\":1"), "日活请求固定schema");
        check(json.contains("\"deviceUid\":\"" + uid + "\""), "日活请求包含匿名设备UID");
        check(json.contains("\"checkedAtMs\":1800000000000"), "日活请求包含检查时间");
        check(!json.toLowerCase().contains("vin")
                        && !json.toLowerCase().contains("mac")
                        && !json.toLowerCase().contains("account")
                        && !json.toLowerCase().contains("token")
                        && !json.toLowerCase().contains("password"),
                "日活请求不得包含VIN/MAC/账号/令牌字段");
        check(new String(DailyActivePolicy.utf8("日活"), StandardCharsets.UTF_8).equals("日活"),
                "UTF-8字段稳定");
    }

    private static void rejectsMissingIdentityAndVersion() {
        String uid = LogUploadPolicy.deriveDeviceUid("daily-test-device");
        expectInvalid(() -> DailyActivePolicy.buildRequestJson(
                "bad", uid, "4.6.28-min", 628, "16", "vivo", "V2426A", 1L));
        expectInvalid(() -> DailyActivePolicy.buildRequestJson(
                "12345678-1234-1234-1234-123456789abc", "bad",
                "4.6.28-min", 628, "16", "vivo", "V2426A", 1L));
        expectInvalid(() -> DailyActivePolicy.buildRequestJson(
                "12345678-1234-1234-1234-123456789abc", uid,
                "unknown", 0, "16", "vivo", "V2426A", 1L));
    }

    private static void expectInvalid(Runnable action) {
        try {
            action.run();
            throw new AssertionError("非法日活请求必须拒绝");
        } catch (IllegalArgumentException expected) {
            check(true, "非法日活请求被拒绝");
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
