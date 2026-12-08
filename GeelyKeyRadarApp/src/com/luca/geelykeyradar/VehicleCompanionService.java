package com.luca.geelykeyradar;

import android.companion.CompanionDeviceService;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;

/**
 * 伴生设备出现/消失回调（Android 12+）。
 *
 * 系统绑定该服务时只会提升本进程优先级并唤醒我们；车辆鉴权与车控仍走原有链路。
 * Android 16 使用 DevicePresenceEvent，旧系统继续兼容字符串回调。
 */
public class VehicleCompanionService extends CompanionDeviceService {
    private long lastWakeAtMs;

    @Override
    public void onCreate() {
        super.onCreate();
        DiagnosticLog.initialize(this);
        DiagnosticLog.event("Lifecycle", "COMPANION_SERVICE_CREATE",
                "sdk=" + Build.VERSION.SDK_INT + " associated="
                        + CompanionDeviceSupport.isAssociated(this));
    }

    @Override
    public void onDeviceAppeared(String address) {
        super.onDeviceAppeared(address);
        CompanionDeviceSupport.recordPresence(this, true, address);
        DiagnosticLog.event("Lifecycle", "COMPANION_DEVICE_APPEARED",
                "addr_id=" + DiagnosticLog.fingerprint(address));
        wakeOnce();
    }

    @Override
    public void onDeviceDisappeared(String address) {
        super.onDeviceDisappeared(address);
        CompanionDeviceSupport.recordPresence(this, false, address);
        DiagnosticLog.event("Lifecycle", "COMPANION_DEVICE_DISAPPEARED",
                "addr_id=" + DiagnosticLog.fingerprint(address));
    }

    /** 两路旧/新回调可能同时到达，2 秒内只拉起一次服务。 */
    void wakeOnce() {
        long now = SystemClock.elapsedRealtime();
        if (lastWakeAtMs > 0L && now - lastWakeAtMs < 2000L) return;
        lastWakeAtMs = now;
        wakePassiveService(this);
    }

    /** 系统级出现事件只拉起服务并请求通知桥接恢复，不直接发送解锁或上锁。 */
    private static void wakePassiveService(Context context) {
        try {
            Intent service = new Intent(context, PassiveKeyService.class);
            service.setAction(PassiveKeyService.ACTION_START);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(service);
            } else {
                context.startService(service);
            }
            ServiceWatchdogReceiver.schedule(context);
            KeyNotificationBridgeService.requestImmediateRecovery(context);
        } catch (Throwable error) {
            DiagnosticLog.bridgeError("Lifecycle", "COMPANION_WAKE_ERROR", error);
        }
    }

}
