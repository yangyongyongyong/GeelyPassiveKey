package com.luca.geelykeyradar;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** 静默日活统计：每天最多一次，不读写日志、不阻塞车控。 */
final class DailyActiveReporter {
    private static final String PREFS = "daily_active_prefs";
    private static final String KEY_LAST_SUCCESS_DAY = "last_success_day";
    private static final String KEY_LAST_ATTEMPT_MS = "last_attempt_ms";
    private static final String KEY_FAILURES = "consecutive_failures";
    private static final String KEY_LAST_ERROR = "last_error";
    private static final long CHECK_INTERVAL_MS = 30L * 60L * 1000L;
    private static final ScheduledExecutorService EXECUTOR = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "geely-daily-active");
        thread.setDaemon(true);
        return thread;
    });
    private static long lastCheckAtMs;
    private static volatile boolean scheduled;

    private DailyActiveReporter() {
    }

    static void maybeReport(Context context) {
        Context app = context == null ? null : context.getApplicationContext();
        if (app == null) return;
        synchronized (DailyActiveReporter.class) {
            long nowMono = android.os.SystemClock.elapsedRealtime();
            if (lastCheckAtMs > 0L && nowMono - lastCheckAtMs < CHECK_INTERVAL_MS) return;
            lastCheckAtMs = nowMono;
        }
        SharedPreferences prefs = prefs(app);
        long now = System.currentTimeMillis();
        String lastDay = prefs.getString(KEY_LAST_SUCCESS_DAY, "");
        long lastAttempt = prefs.getLong(KEY_LAST_ATTEMPT_MS, 0L);
        int failures = Math.max(0, prefs.getInt(KEY_FAILURES, 0));
        if (!DailyActivePolicy.shouldAttempt(lastDay, lastAttempt, now, failures)) return;
        prefs.edit().putLong(KEY_LAST_ATTEMPT_MS, now).apply();
        if (!hasNetwork(app)) {
            prefs.edit().putString(KEY_LAST_ERROR, "network_unavailable").apply();
            // 无网络不增加失败次数，保持下一次前台检查可重试。
            return;
        }
        scheduled = true;
        EXECUTOR.execute(() -> send(app, now));
    }

    private static void send(Context app, long startedAtMs) {
        HttpURLConnection connection = null;
        try {
            String json = DailyActivePolicy.buildRequestJson(
                    LogUploadClient.installId(app), DeviceUid.get(app),
                    AppBuildInfo.versionName(app),
                    (int) Math.min(Integer.MAX_VALUE, AppBuildInfo.versionCode(app)),
                    Build.VERSION.RELEASE, Build.BRAND, Build.MODEL, startedAtMs);
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            connection = (HttpURLConnection) new URL(DailyActivePolicy.ENDPOINT).openConnection();
            connection.setConnectTimeout(15_000);
            connection.setReadTimeout(20_000);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "GeelyPassiveKey/" + AppBuildInfo.versionName(app));
            connection.setFixedLengthStreamingMode(body.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(body);
            }
            int status = connection.getResponseCode();
            String response = readResponse(status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream());
            if (status >= 200 && status < 300) {
                JSONObject parsed = response.isEmpty() ? new JSONObject() : new JSONObject(response);
                if (parsed.optBoolean("ok", false)) {
                    prefs(app).edit()
                            .putString(KEY_LAST_SUCCESS_DAY, DailyActivePolicy.utcDay(startedAtMs))
                            .putInt(KEY_FAILURES, 0)
                            .remove(KEY_LAST_ERROR)
                            .apply();
                    DiagnosticLog.event("Telemetry", "DAILY_ACTIVE_SENT",
                            "day=" + DailyActivePolicy.utcDay(startedAtMs) + " http=" + status);
                    return;
                }
            }
            fail(app, "http_" + status);
        } catch (Throwable error) {
            fail(app, error.getClass().getSimpleName());
        } finally {
            if (connection != null) connection.disconnect();
            scheduled = false;
        }
    }

    private static void fail(Context app, String reason) {
        SharedPreferences prefs = prefs(app);
        int failures = Math.min(30, prefs.getInt(KEY_FAILURES, 0) + 1);
        prefs.edit()
                .putInt(KEY_FAILURES, failures)
                .putString(KEY_LAST_ERROR, reason)
                .apply();
        DiagnosticLog.detail("Telemetry", "DAILY_ACTIVE_FAILED",
                "reason=" + reason + " failures=" + failures
                        + " retry_ms=" + DailyActivePolicy.retryDelayMs(failures));
    }

    private static boolean hasNetwork(Context context) {
        try {
            ConnectivityManager manager = (ConnectivityManager) context.getSystemService(
                    Context.CONNECTIVITY_SERVICE);
            if (manager == null) return false;
            Network network = manager.getActiveNetwork();
            if (network == null) return false;
            NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
            return capabilities != null
                    && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static String readResponse(InputStream input) throws Exception {
        if (input == null) return "";
        try (InputStream stream = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = stream.read(buffer)) != -1) output.write(buffer, 0, count);
            return output.toString(StandardCharsets.UTF_8.name());
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
