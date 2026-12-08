package com.luca.geelykeyradar;

import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** 每日匿名活跃统计的日期、退避与请求体规则（纯 Java，不发起网络）。 */
final class DailyActivePolicy {
    static final String ENDPOINT = "https://geelylog.mq.lucadesign.uk/v1/heartbeat";
    static final long RETRY_BASE_MS = 6L * 60L * 60L * 1000L;
    static final long RETRY_MAX_MS = 24L * 60L * 60L * 1000L;
    private static final int MAX_META_CHARS = 60;

    private DailyActivePolicy() {
    }

    /** 服务端按 UTC 自然日去重，客户端也用同一口径避免跨时区重复。 */
    static String utcDay(long wallMs) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date(wallMs));
    }

    /** 已成功上报当天后不再请求；失败则按小时级退避，避免离线或服务故障时频繁打扰网络。 */
    static boolean shouldAttempt(String lastSuccessDay, long lastAttemptAtMs,
                                 long nowWallMs, int consecutiveFailures) {
        String today = utcDay(nowWallMs);
        if (today.equals(lastSuccessDay)) return false;
        // 从未尝试过：立即上报。只有记录到真实尝试后，才应用失败退避。
        if (lastAttemptAtMs <= 0L) return true;
        if (nowWallMs < lastAttemptAtMs) return true;
        // 失败次数为0代表尝试已发出但尚未回写失败（例如进程被杀），不把当天永久卡死。
        if (consecutiveFailures <= 0) return true;
        // 尝试本身已经发生在退避窗口之外，说明可以继续；失败次数只决定窗口长度。
        return nowWallMs - lastAttemptAtMs >= retryDelayMs(consecutiveFailures - 1);
    }

    /** 失败次数增加时按 6h/12h/24h 退避，上限 24h。 */
    static long retryDelayMs(int consecutiveFailures) {
        int exponent = Math.max(0, Math.min(2, consecutiveFailures));
        return Math.min(RETRY_MAX_MS, RETRY_BASE_MS << exponent);
    }

    static String buildRequestJson(String installId, String deviceUid, String appVersion,
                                   int versionCode, String androidRelease,
                                   String brand, String model, long checkedAtMs) {
        if (!LogUploadPolicy.validInstallId(installId)) {
            throw new IllegalArgumentException("安装ID无效");
        }
        if (!LogUploadPolicy.validDeviceUid(deviceUid)) {
            throw new IllegalArgumentException("日志UID无效");
        }
        String version = clean(appVersion);
        if (version.isEmpty() || "unknown".equals(version) || versionCode <= 0) {
            throw new IllegalArgumentException("缺少App版本");
        }
        return "{"
                + "\"schema\":1,"
                + "\"installId\":\"" + LogUploadPolicy.jsonEscape(installId) + "\","
                + "\"deviceUid\":\"" + LogUploadPolicy.jsonEscape(deviceUid) + "\","
                + "\"appVersion\":\"" + LogUploadPolicy.jsonEscape(version) + "\","
                + "\"versionCode\":" + versionCode + ","
                + "\"androidRelease\":\"" + LogUploadPolicy.jsonEscape(clean(androidRelease)) + "\","
                + "\"brand\":\"" + LogUploadPolicy.jsonEscape(clean(brand)) + "\","
                + "\"model\":\"" + LogUploadPolicy.jsonEscape(clean(model)) + "\","
                + "\"checkedAtMs\":" + Math.max(0L, checkedAtMs)
                + "}";
    }

    /** 只保留机型元数据的短 token，避免任何异常文本或控制字符进入统计表。 */
    private static String clean(String value) {
        if (value == null) return "unknown";
        String result = value.replaceAll("[\\p{Cntrl}]", " ")
                .replaceAll("\\s+", " ").trim();
        if (result.isEmpty()) return "unknown";
        return result.length() <= MAX_META_CHARS ? result : result.substring(0, MAX_META_CHARS);
    }

    static byte[] utf8(String value) {
        return value == null ? new byte[0] : value.getBytes(StandardCharsets.UTF_8);
    }
}
