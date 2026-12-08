package com.luca.geelykeyradar;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * ColorOS 周期看门狗。
 *
 * GitHub 实测（dont-kill-my-app #4396）表明周期 JobScheduler 任务能在厂商
 * o-kill 后继续被系统调度，用来补 AlarmManager 闹钟可能被清理的情况。
 * 只在 ColorOS 系且用户开启无感服务时注册，不改变其他机型的功耗。
 */
public final class WatchdogJobService extends JobService {
    static final int JOB_ID = 0x5758;
    static final long PERIOD_MS = 15 * 60 * 1000L;

    static void schedule(Context context) {
        if (context == null) return;
        boolean enabled = new VehicleIdentityStore(context).isServiceEnabled();
        boolean oppoFamily = OppoBackgroundPolicy.isOppoFamily(Build.MANUFACTURER, Build.BRAND);
        if (!WatchdogPolicy.shouldScheduleJob(oppoFamily, enabled)) {
            cancel(context);
            return;
        }
        try {
            JobScheduler scheduler = (JobScheduler) context.getSystemService(
                    Context.JOB_SCHEDULER_SERVICE);
            if (scheduler == null) return;
            JobInfo job = new JobInfo.Builder(JOB_ID,
                    new ComponentName(context, WatchdogJobService.class))
                    .setPeriodic(PERIOD_MS)
                    .setPersisted(true)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NONE)
                    .build();
            scheduler.schedule(job);
        } catch (Throwable error) {
            DiagnosticLog.bridgeError("Lifecycle", "JOB_WATCHDOG_SCHEDULE_ERROR", error);
        }
    }

    static void cancel(Context context) {
        if (context == null) return;
        try {
            JobScheduler scheduler = (JobScheduler) context.getSystemService(
                    Context.JOB_SCHEDULER_SERVICE);
            if (scheduler != null) scheduler.cancel(JOB_ID);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        DiagnosticLog.initialize(this);
        boolean enabled = new VehicleIdentityStore(this).isServiceEnabled();
        boolean running = PassiveKeyService.isRunning();
        if (!WatchdogPolicy.shouldRestartService(enabled, running)) {
            DiagnosticLog.detail("Lifecycle", "JOB_WATCHDOG_IDLE",
                    "service_enabled=" + enabled + " service_running=" + running);
            return false;
        }
        DiagnosticLog.event("Lifecycle", "JOB_WATCHDOG_RESTART", "service_running=false");
        try {
            Intent service = new Intent(this, PassiveKeyService.class);
            service.setAction(PassiveKeyService.ACTION_START);
            startForegroundService(service);
        } catch (Throwable error) {
            DiagnosticLog.bridgeError("Lifecycle", "JOB_WATCHDOG_START_ERROR", error);
        }
        // 同时恢复闹钟，保证 Job 与 Alarm 两条看门狗不会因一次重启互相丢失。
        ServiceWatchdogReceiver.scheduleAlarmOnly(this);
        return false;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        // 系统提前停止周期任务时保留重试，下次仍会检查服务。
        return true;
    }
}
