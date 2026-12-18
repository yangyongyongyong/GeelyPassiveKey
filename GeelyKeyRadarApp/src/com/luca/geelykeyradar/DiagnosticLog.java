package com.luca.geelykeyradar;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Future;

/** 主服务与通知/银河桥接共用的日志入口，观测失败不会中断车控。 */
final class DiagnosticLog {
    private static volatile DiagnosticLogStore store;
    private static volatile Context appContext;
    private static String environment = "environment=not_initialized";
    private static volatile String traceRun = "none";
    private static volatile String deviceUid = "unavailable";
    private static volatile String appVersion = "unknown";
    private static volatile ProcessExitSummary latestExitSummary = ProcessExitSummary.none();
    private static long lastBridgeErrorAtMs;
    private static volatile String lastProcessStageName = "";
    private static volatile long lastProcessStageAtMs = 0L;
    private static final java.util.concurrent.ExecutorService PROCESS_STAGE_EXECUTOR =
            java.util.concurrent.Executors.newSingleThreadExecutor(task -> {
                Thread t = new Thread(task, "geely-proc-stage");
                t.setDaemon(true);
                return t;
            });

    /** 每个进程初始化一次随机会话和本地脱敏盐，不写出偏好原文。 */
    static synchronized void initialize(Context context) {
        if (store != null || context == null) return;
        try {
            Context application = context.getApplicationContext();
            SharedPreferences settings = application.getSharedPreferences("diagnostic_log", Context.MODE_PRIVATE);
            String salt = settings.getString("local_salt", "");
            if (salt.isEmpty()) {
                salt = UUID.randomUUID().toString();
                settings.edit().putString("local_salt", salt).apply();
            }
            appContext = application;
            String session = UUID.randomUUID().toString().substring(0, 8);
            appVersion = AppBuildInfo.label(application);
            store = new DiagnosticLogStore(application.getFilesDir(), session, Process.myPid(), salt, appVersion);
            deviceUid = DeviceUid.get(application);
            environment = currentEnvironment();
            // 启动时先落下当天进程退出原因，服务随后BEGIN时即可在首页/日志中引用。
            recordProcessExitSummary(application);
            event("Lifecycle", "PROCESS_START", environment);
            recordPreviousExits(application);
            recordProcessStarts(application);
        } catch (RuntimeException unavailable) {
            Log.w("PassiveDiagnostics", "日志初始化失败 " + unavailable.getClass().getSimpleName());
        }
    }

    /** 关键生命周期、请求和结果落入独立事件日志及最近十条列表。 */
    static void event(String source, String event, String fields) {
        write(true, source, event, fields);
    }

    /** 采样、计数和等待细节只进入固定容量诊断文件。 */
    static void detail(String source, String event, String fields) {
        write(false, source, event, fields);
    }

    /** 桥接异常全部进入诊断文件，关键日志每五秒至多提升一次，避免后台重试淹没现场。 */
    static void bridgeError(String source, String event, Throwable error) {
        String fields = DiagnosticText.errorSummary(error);
        detail(source, event, fields);
        long now = SystemClock.elapsedRealtime();
        synchronized (DiagnosticLog.class) {
            if (lastBridgeErrorAtMs > 0L && now - lastBridgeErrorAtMs < 5000L) return;
            lastBridgeErrorAtMs = now;
        }
        event(source, event, fields);
    }

    /** 对任何观测异常隔离，原始消息不作为失败兜底输出，防止隐私泄露。 */
    private static void write(boolean important, String source, String event, String fields) {
        DiagnosticLogStore current = store;
        if (current == null) return;
        try {
            String line = current.log(important, source, event,
                    "uid=" + deviceUid + " trace_run=" + traceRun + " " + fields,
                    System.currentTimeMillis(), SystemClock.elapsedRealtime());
            if (important) Log.i("PassiveDiagnostics", line);
            else Log.d("PassiveDiagnostics", line);
        } catch (RuntimeException unavailable) {
            Log.w("PassiveDiagnostics", "日志观测失败 " + unavailable.getClass().getSimpleName());
        }
    }

    /** 输出旧服务实例是否正常结束，并返回当前运行号。 */
    static String serviceStarted() {
        String run = UUID.randomUUID().toString().substring(0, 8);
        traceRun = run;
        DiagnosticLogStore current = store;
        if (current != null) current.serviceStarted(run, System.currentTimeMillis(), SystemClock.elapsedRealtime());
        return run;
    }

    /** 记录正常服务停止，进程共享的日志线程保留供通知服务继续写入。 */
    static void serviceStopped(String run) {
        DiagnosticLogStore current = store;
        if (current != null) current.serviceStopped(run, System.currentTimeMillis(), SystemClock.elapsedRealtime());
        if (run.equals(traceRun)) traceRun = "none";
    }

    /** 界面只显示最近十条脱敏关键事件。 */
    static String recentText() {
        DiagnosticLogStore current = store;
        if (current == null) return "暂无日志";
        // UID已在维护页单独显示；日志正文仍保留，仅避免最近日志每行重复。
        return current.recentText().replaceAll("uid=GPK-[0-9A-F-]+ ", "");
    }

    /** 返回日志队列、丢失计数和容量。 */
    static String health() {
        DiagnosticLogStore current = store;
        return current == null ? "logging=unavailable" : current.health();
    }

    /** 返回固定日志UID，供界面复制和上传元数据使用。 */
    static String deviceUid() {
        return deviceUid;
    }

    /** 当前进程启动后缓存的最近一次系统退出；不能在每500ms心跳中反复查询Binder。 */
    static ProcessExitSummary processExitSummary() {
        return latestExitSummary;
    }

    /** 只读取最近一条退出记录，确保用户刚刚强停/划掉时不会被更早的冻结记录覆盖。 */
    private static ProcessExitSummary readLatestExit(Context context) {
        if (context == null || Build.VERSION.SDK_INT < 30) {
            return ProcessExitSummary.unavailable("REQUIRES_API_30");
        }
        try {
            ActivityManager manager = (ActivityManager) context.getApplicationContext()
                    .getSystemService(Context.ACTIVITY_SERVICE);
            if (manager == null) return ProcessExitSummary.none();
            List<ApplicationExitInfo> exits = manager.getHistoricalProcessExitReasons(
                    context.getPackageName(), 0, 3);
            for (ApplicationExitInfo exit : exits) {
                if (exit == null) continue;
                int reason = exit.getReason();
                ProcessStateSummaryCodec.State state = ProcessStateSummaryCodec.decode(
                        exit.getProcessStateSummary());
                long stageAgeMs = ProcessStateSummaryCodec.stageAgeAtExitMs(
                        state, exit.getTimestamp());
                return new ProcessExitSummary(true, reason, exitReason(reason),
                        exit.getTimestamp(), exit.getImportance(), "",
                        oneLine(exit.getDescription(), 160), state.stage, stageAgeMs);
            }
        } catch (RuntimeException ignored) {
            return ProcessExitSummary.unavailable("QUERY_FAILED");
        }
        return ProcessExitSummary.unavailable("NO_RECORDS");
    }

    static final class ProcessExitSummary {
        final boolean available;
        final int reasonCode;
        final String reason;
        final long atWallMs;
        final int importance;
        final String unavailableReason;
        final String description;
        final String processStage;
        final long processStageAgeMs;

        private ProcessExitSummary(boolean available, int reasonCode, String reason,
                                   long atWallMs, int importance, String unavailableReason,
                                   String description, String processStage, long processStageAgeMs) {
            this.available = available;
            this.reasonCode = reasonCode;
            this.reason = reason;
            this.atWallMs = atWallMs;
            this.importance = importance;
            this.unavailableReason = unavailableReason == null ? "" : unavailableReason;
            this.description = description == null ? "" : description;
            this.processStage = processStage == null ? "" : processStage;
            this.processStageAgeMs = processStageAgeMs;
        }

        static ProcessExitSummary none() {
            return new ProcessExitSummary(false, 0, "NONE", 0L, 0, "",
                    "", "", -1L);
        }

        static ProcessExitSummary unavailable(String reason) {
            return new ProcessExitSummary(false, 0, "NONE", 0L, 0, reason,
                    "", "", -1L);
        }

        boolean isSystemFreeze() {
            return available && "FREEZER".equals(reason);
        }

        boolean isUserInitiated() {
            // ColorOS 电池管理强停会伪装成 USER_REQUESTED；厂商说明优先于通用原因码。
            if (OppoBackgroundPolicy.classifyExit(reasonCode, description)
                    != OppoBackgroundPolicy.ExitKind.NONE) {
                return false;
            }
            return BackgroundHealthPolicy.isUserInitiatedExit(reasonCode);
        }
    }

    /** 当前进程启动时固化的安装包版本。 */
    static String appVersion() {
        return appVersion;
    }

    /** 返回仅供日志关联的本机短指纹。 */
    static String fingerprint(String value) {
        DiagnosticLogStore current = store;
        return current == null ? "unavailable" : current.fingerprint(value);
    }

    /** 导出包含版本和状态快照的ZIP，调用方在后台等待结果。 */
    static Future<File> export(File destination, String snapshot) {
        return export(destination, snapshot, java.util.Collections.emptyMap());
    }

    /** 兼容性上传可附带原始 BLE 抓取附件；普通导出不传附件，保持原白名单。 */
    static Future<File> export(File destination, String snapshot, Map<String, String> extraTexts) {
        DiagnosticLogStore current = store;
        if (current == null) throw new IllegalStateException("日志尚未初始化");
        event("User", "EXPORT_REQUEST", "");
        return current.export(destination, "trace_run=" + traceRun + " " + currentEnvironment() + "\n" + snapshot,
                System.currentTimeMillis(), SystemClock.elapsedRealtime(), extraTexts);
    }

    /** 动作交付后截取最近三分钟，写入私有动作快照目录并异步限数。 */
    static Future<File> captureActionSnapshot(String action, String snapshot) {
        DiagnosticLogStore current = store;
        if (current == null) throw new IllegalStateException("日志尚未初始化");
        return current.captureActionSnapshot(action, "trace_run=" + traceRun + " " + currentEnvironment()
                + "\n" + snapshot, System.currentTimeMillis(), SystemClock.elapsedRealtime());
    }

    /** 返回自动动作快照数量和占用。 */
    static String actionSnapshotHealth() {
        DiagnosticLogStore current = store;
        return current == null ? "action_snapshots=unavailable" : current.actionSnapshotHealth();
    }

    /** 手动打包现有动作快照，不改变留存数量。 */
    static Future<File> exportActionSnapshots(File destination, String snapshot) {
        DiagnosticLogStore current = store;
        if (current == null) throw new IllegalStateException("日志尚未初始化");
        return current.exportActionSnapshots(destination,
                "trace_run=" + traceRun + " " + currentEnvironment() + "\n" + snapshot,
                System.currentTimeMillis(), SystemClock.elapsedRealtime());
    }

    /** 动态读取当前活跃或已安装的官方客户端版本，避免官方热升级后日志仍沿用进程启动时的旧版本。 */
    private static String currentEnvironment() {
        Context ctx = appContext;
        String officialVer = "unavailable";
        if (ctx != null) {
            String pkg = KeyNotificationBridgeService.getActiveOfficialPackage();
            if (!OfficialBrandPolicy.isOfficialPackage(pkg)) {
                pkg = OfficialTarget.resolveConfiguredPackage(ctx);
            }
            officialVer = packageVersion(ctx, pkg);
            if ("unavailable".equals(officialVer) && !GeelyBridge.GEELY_PKG.equals(pkg)) {
                officialVer = packageVersion(ctx, GeelyBridge.GEELY_PKG);
            }
        }
        String env = "device_uid=" + deviceUid
                + " app=" + appVersion
                + " official_app=" + officialVer
                + " android=" + Build.VERSION.RELEASE + " sdk=" + Build.VERSION.SDK_INT
                + " brand=" + Build.BRAND + " model=" + Build.MODEL;
        environment = env;
        return env;
    }

    /** 清空两组日志分段，保持本地脱敏盐和生命周期标记。 */
    static void clear() {
        DiagnosticLogStore current = store;
        if (current != null) current.clear(System.currentTimeMillis(), SystemClock.elapsedRealtime());
    }

    /** 仅获取应用版本，不读取账号或官方私有存储。 */
    private static String packageVersion(Context context, String packageName) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(packageName, 0);
            return info.versionName + "(" + info.getLongVersionCode() + ")";
        } catch (Exception unavailable) {
            return "unavailable";
        }
    }

    /** Android11及以上获取本应用最近三次退出原因，旧系统明确记录不支持。 */
    private static void recordPreviousExits(Context context) {
        if (Build.VERSION.SDK_INT < 30) {
            event("Lifecycle", "PROCESS_EXIT_HISTORY", "supported=false");
            return;
        }
        try {
            ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (manager == null) return;
            List<ApplicationExitInfo> exits = manager.getHistoricalProcessExitReasons(context.getPackageName(), 0, 3);
            if (exits.isEmpty()) event("Lifecycle", "PROCESS_EXIT_HISTORY", "records=0");
            for (ApplicationExitInfo exit : exits) {
                ProcessStateSummaryCodec.State state = ProcessStateSummaryCodec.decode(
                        exit.getProcessStateSummary());
                event("Lifecycle", "PREVIOUS_PROCESS_EXIT", "pid=" + exit.getPid()
                        + " at_ms=" + exit.getTimestamp() + " reason=" + exitReason(exit.getReason())
                        + " reason_code=" + exit.getReason() + " status=" + exit.getStatus()
                        + " importance=" + exit.getImportance() + " pss_kb=" + exit.getPss()
                        + " rss_kb=" + exit.getRss()
                        + " description=" + oneLine(exit.getDescription(), 160)
                        + " process_state=" + ProcessStateSummaryCodec.display(
                                state, SystemClock.elapsedRealtime()));
            }
        } catch (RuntimeException unavailable) {
            detail("Lifecycle", "PROCESS_EXIT_HISTORY_ERROR", DiagnosticText.errorSummary(unavailable));
        }
    }

    /** 只要最近三条历史中有一条系统冻结，就为本次启动生成一条可用于首页的摘要。 */
    private static void recordProcessExitSummary(Context context) {
        ProcessExitSummary summary = readLatestExit(context);
        latestExitSummary = summary;
        if (!summary.available) {
            event("Lifecycle", "PROCESS_EXIT_SUMMARY", "available=false reason="
                    + summary.unavailableReason);
            return;
        }
        event("Lifecycle", "PROCESS_EXIT_SUMMARY", "available=true reason=" + summary.reason
                + " reason_code=" + summary.reasonCode + " at_ms=" + summary.atWallMs
                + " importance=" + summary.importance
                + " freezer=" + summary.isSystemFreeze()
                + " description=" + summary.description
                + " process_stage=" + summary.processStage
                + " process_stage_age_ms=" + summary.processStageAgeMs);
    }

    /** 进程死亡前异步节流写入最多128字节阶段摘要，避免高频广播回调在主线程同步阻塞 Binder。 */
    static void setProcessStage(Context context, String stage, String detail) {
        if (context == null || stage == null || stage.isEmpty() || Build.VERSION.SDK_INT < 30) return;
        long nowMono = SystemClock.elapsedRealtime();
        if (stage.equals(lastProcessStageName)
                && lastProcessStageAtMs > 0L && (nowMono - lastProcessStageAtMs) < 5_000L) {
            return;
        }
        lastProcessStageName = stage;
        lastProcessStageAtMs = nowMono;
        final Context app = context.getApplicationContext();
        final long wallNow = System.currentTimeMillis();
        try {
            PROCESS_STAGE_EXECUTOR.execute(() -> {
                try {
                    ActivityManager manager = (ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
                    if (manager == null) return;
                    ProcessStateSummaryCodec.State state = new ProcessStateSummaryCodec.State(
                            stage, nowMono, wallNow, detail);
                    manager.setProcessStateSummary(ProcessStateSummaryCodec.encode(state));
                } catch (Throwable ignored) {
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /** Android 15+ 的进程启动原因；单独隔离，旧系统不解析新类型。 */
    private static void recordProcessStarts(Context context) {
        if (Build.VERSION.SDK_INT < 35) {
            event("Lifecycle", "PROCESS_START_HISTORY", "supported=false");
            return;
        }
        Api35.record(context);
    }

    private static final class Api35 {
        static void record(Context context) {
            try {
                ActivityManager manager = (ActivityManager) context.getApplicationContext()
                        .getSystemService(Context.ACTIVITY_SERVICE);
                if (manager == null) return;
                java.util.List<android.app.ApplicationStartInfo> starts =
                        manager.getHistoricalProcessStartReasons(3);
                if (starts.isEmpty()) {
                    event("Lifecycle", "PROCESS_START_HISTORY", "records=0");
                    return;
                }
                for (android.app.ApplicationStartInfo start : starts) {
                    if (start == null) continue;
                    String component = Build.VERSION.SDK_INT >= 36
                            ? startComponent(start.getStartComponent()) : "unknown";
                    event("Lifecycle", "PREVIOUS_PROCESS_START",
                            "pid=" + start.getPid()
                                    + " reason=" + startReason(start.getReason())
                                    + " reason_code=" + start.getReason()
                                    + " start_type=" + startType(start.getStartType())
                                    + " start_component=" + component
                                    + " startup_state=" + start.getStartupState()
                                    + " force_stopped=" + start.wasForceStopped());
                }
            } catch (Throwable error) {
                detail("Lifecycle", "PROCESS_START_HISTORY_ERROR",
                        DiagnosticText.errorSummary(error));
            }
        }

        private static String startReason(int reason) {
            switch (reason) {
                case android.app.ApplicationStartInfo.START_REASON_ALARM: return "ALARM";
                case android.app.ApplicationStartInfo.START_REASON_BACKUP: return "BACKUP";
                case android.app.ApplicationStartInfo.START_REASON_BOOT_COMPLETE: return "BOOT_COMPLETE";
                case android.app.ApplicationStartInfo.START_REASON_BROADCAST: return "BROADCAST";
                case android.app.ApplicationStartInfo.START_REASON_CONTENT_PROVIDER: return "CONTENT_PROVIDER";
                case android.app.ApplicationStartInfo.START_REASON_JOB: return "JOB";
                case android.app.ApplicationStartInfo.START_REASON_LAUNCHER: return "LAUNCHER";
                case android.app.ApplicationStartInfo.START_REASON_LAUNCHER_RECENTS: return "LAUNCHER_RECENTS";
                case android.app.ApplicationStartInfo.START_REASON_PUSH: return "PUSH";
                case android.app.ApplicationStartInfo.START_REASON_SERVICE: return "SERVICE";
                case android.app.ApplicationStartInfo.START_REASON_START_ACTIVITY: return "START_ACTIVITY";
                default: return "OTHER";
            }
        }

        private static String startType(int type) {
            switch (type) {
                case android.app.ApplicationStartInfo.START_TYPE_COLD: return "COLD";
                case android.app.ApplicationStartInfo.START_TYPE_WARM: return "WARM";
                case android.app.ApplicationStartInfo.START_TYPE_HOT: return "HOT";
                default: return "UNSET";
            }
        }

        private static String startComponent(int component) {
            switch (component) {
                case android.app.ApplicationStartInfo.START_COMPONENT_ACTIVITY: return "ACTIVITY";
                case android.app.ApplicationStartInfo.START_COMPONENT_BROADCAST: return "BROADCAST";
                case android.app.ApplicationStartInfo.START_COMPONENT_SERVICE: return "SERVICE";
                case android.app.ApplicationStartInfo.START_COMPONENT_CONTENT_PROVIDER: return "CONTENT_PROVIDER";
                default: return "OTHER";
            }
        }
    }

    private static String oneLine(String value, int max) {
        if (value == null) return "";
        String cleaned = value.replace('\n', ' ').replace('\r', ' ').trim();
        return cleaned.length() <= max ? cleaned : cleaned.substring(0, max) + "…";
    }

    /** 退出原因同时保留数值，厂商未知原因也可继续关联。 */
    private static String exitReason(int reason) {
        switch (reason) {
            case ApplicationExitInfo.REASON_LOW_MEMORY: return "LOW_MEMORY";
            case ApplicationExitInfo.REASON_CRASH: return "CRASH";
            case ApplicationExitInfo.REASON_CRASH_NATIVE: return "CRASH_NATIVE";
            case ApplicationExitInfo.REASON_ANR: return "ANR";
            case ApplicationExitInfo.REASON_USER_REQUESTED: return "USER_REQUESTED";
            case ApplicationExitInfo.REASON_USER_STOPPED: return "USER_STOPPED";
            case ApplicationExitInfo.REASON_PERMISSION_CHANGE: return "PERMISSION_CHANGE";
            case ApplicationExitInfo.REASON_SIGNALED: return "SIGNALED";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: return "RESOURCE_USAGE";
            case 14: return Build.VERSION.SDK_INT >= 33 ? "FREEZER" : "OTHER_OR_UNKNOWN";
            default: return "OTHER_OR_UNKNOWN";
        }
    }
}
