package com.luca.geelykeyradar;

import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.os.Build;
import android.os.SystemClock;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Android 16 的 BLE RSSI 实时测距包装。
 *
 * 所有 API 36 类型都放在 Api36 内，Android 10–15 只加载外层类，不会解析
 * 不存在的 ranging 类型。测距只用于界面展示和日志，不参与解锁阈值或车控。
 */
final class BleRangingController {
    interface Listener {
        void onState(boolean active, String message);

        void onResult(RangingDisplayPolicy.Input input);
    }

    private Engine engine;
    private final RangingDisplayPolicy.SessionGate sessionGate = new RangingDisplayPolicy.SessionGate();
    private String lastPlatformReason = "";

    static boolean isSupported(Context context) {
        if (context == null || Build.VERSION.SDK_INT < 36) return false;
        if (platformBlocked(context)) return false;
        return Api36.isSupported(context);
    }

    static String supportSummary(Context context) {
        if (Build.VERSION.SDK_INT < 36) return "需要 Android 16（API 36）";
        String platformReason = platformBlockedReason(context);
        if (!platformReason.isEmpty()) return platformReason;
        if (!isSupported(context)) return "系统未提供 RANGING_SERVICE";
        return "可用 BLE RSSI 测距（是否支持由系统能力决定）";
    }

    private static String platformBlockedReason(Context context) {
        if (context == null) return "";
        return RangingDisplayPolicy.platformBlockedReason(Build.MANUFACTURER, Build.BRAND, Build.MODEL);
    }

    private static boolean platformBlocked(Context context) {
        return !platformBlockedReason(context).isEmpty();
    }

    boolean start(Context context, String address, Listener listener) {
        if (context == null || address == null || address.isEmpty()) return false;
        stop();
        if (Build.VERSION.SDK_INT < 36) return false;
        String platformReason = platformBlockedReason(context);
        if (!platformReason.isEmpty()) {
            lastPlatformReason = platformReason;
            if (listener != null) listener.onState(false, platformReason);
            DiagnosticLog.event("Ranging", "UNAVAILABLE", "reason=OEM_SYSTEM_SERVICE_CRASH_RISK");
            return false;
        }
        long now = SystemClock.elapsedRealtime();
        if (!RangingDisplayPolicy.canStart(sessionGate, address, now)) {
            String reason = RangingDisplayPolicy.startBlockedReason(sessionGate, address, now);
            if (listener != null) listener.onState(false, reason);
            DiagnosticLog.detail("Ranging", "START_BLOCKED", "address_id="
                    + DiagnosticLog.fingerprint(address) + " reason=" + reason.replace(' ', '_'));
            return false;
        }
        engine = new Api36(sessionGate);
        boolean started = engine.start(context, address, listener);
        if (!started) {
            engine = null;
            sessionGate.recordFailure(SystemClock.elapsedRealtime());
            return false;
        }
        sessionGate.recordStart(address, now);
        return true;
    }

    String lastPlatformReason() {
        return lastPlatformReason;
    }

    void stop() {
        Engine current = engine;
        engine = null;
        if (current != null) {
            current.stop();
            sessionGate.recordStop(SystemClock.elapsedRealtime());
        }
    }

    boolean isActive() {
        return engine != null && engine.isActive();
    }

    private interface Engine {
        boolean start(Context context, String address, Listener listener);

        void stop();

        boolean isActive();
    }

    private static final class Api36 implements Engine {
        private final RangingDisplayPolicy.SessionGate gate;
        private ExecutorService executor;
        private android.ranging.RangingSession session;
        private android.os.CancellationSignal cancellation;
        private Listener listener;
        private boolean requested;
        private boolean active;

        Api36(RangingDisplayPolicy.SessionGate gate) {
            this.gate = gate;
        }

        static boolean isSupported(Context context) {
            try {
                return context.getApplicationContext().getSystemService(
                        android.ranging.RangingManager.class) != null;
            } catch (Throwable ignored) {
                return false;
            }
        }

        @Override
        public boolean start(Context context, String address, Listener listener) {
            this.listener = listener;
            try {
                if (!BluetoothAdapter.checkBluetoothAddress(address)) {
                    fail("车辆蓝牙地址无效", false);
                    return false;
                }
                android.ranging.RangingManager manager = context.getApplicationContext()
                        .getSystemService(android.ranging.RangingManager.class);
                if (manager == null) {
                    fail("系统未提供 RANGING_SERVICE", false);
                    return false;
                }
                executor = Executors.newSingleThreadExecutor();
                session = manager.createRangingSession(executor, new SessionCallback());
                if (session == null) {
                    fail("无法创建测距会话", true);
                    return false;
                }

                android.ranging.ble.rssi.BleRssiRangingParams rssiParams =
                        new android.ranging.ble.rssi.BleRssiRangingParams.Builder(address)
                                .setRangingUpdateRate(
                                        android.ranging.raw.RawRangingDevice.UPDATE_RATE_FREQUENT)
                                .build();
                android.ranging.raw.RawRangingDevice rawDevice =
                        new android.ranging.raw.RawRangingDevice.Builder()
                                .setRangingDevice(new android.ranging.RangingDevice.Builder().build())
                                .setBleRssiRangingParams(rssiParams)
                                .build();
                android.ranging.raw.RawInitiatorRangingConfig config =
                        new android.ranging.raw.RawInitiatorRangingConfig.Builder()
                                .addRawRangingDevice(rawDevice)
                                .build();
                android.ranging.RangingPreference preference =
                        new android.ranging.RangingPreference.Builder(
                                android.ranging.RangingPreference.DEVICE_ROLE_INITIATOR, config)
                                .setSessionConfig(new android.ranging.SessionConfig.Builder().build())
                                .build();
                cancellation = session.start(preference);
                // 请求已交给系统；必须等待 onStarted 才认为测距真正建立。
                requested = true;
                active = false;
                state(true, "测距请求已提交，等待系统确认");
                DiagnosticLog.event("Ranging", "START_REQUESTED", "technology=BLE_RSSI address_id="
                        + DiagnosticLog.fingerprint(address));
                return true;
            } catch (SecurityException denied) {
                fail("缺少 RANGING 权限或系统策略禁止", false);
                return false;
            } catch (Throwable error) {
                DiagnosticLog.bridgeError("Ranging", "START_ERROR", error);
                fail("系统未开放 android.ranging：" + error.getClass().getSimpleName(), true);
                return false;
            }
        }

        @Override
        public void stop() {
            active = false;
            requested = false;
            if (cancellation != null) {
                try {
                    cancellation.cancel();
                } catch (Throwable ignored) {
                }
                cancellation = null;
            }
            if (session != null) {
                try {
                    session.close();
                } catch (Throwable ignored) {
                }
                session = null;
            }
            if (executor != null) {
                executor.shutdown();
                executor = null;
            }
            listener = null;
            DiagnosticLog.event("Ranging", "STOP", "");
        }

        @Override
        public boolean isActive() {
            return active || requested;
        }

        private final class SessionCallback implements android.ranging.RangingSession.Callback {
            @Override
            public void onOpened() {
                if (!requested) return;
                state(true, "测距会话已打开，等待车辆广播");
            }

            @Override
            public void onOpenFailed(int reason) {
                requested = false;
                active = false;
                markFailure();
                state(false, "打开失败：" + reasonLabel(reason));
            }

            @Override
            public void onStarted(android.ranging.RangingDevice peer, int technology) {
                if (!requested) return;
                requested = false;
                active = true;
                state(true, "已开始：" + RangingDisplayPolicy.technologyLabel(technology));
            }

            @Override
            public void onResults(android.ranging.RangingDevice peer,
                                  android.ranging.RangingData data) {
                if (!requested || data == null || listener == null) return;
                RangingDisplayPolicy.Input input = new RangingDisplayPolicy.Input();
                input.active = true;
                input.available = true;
                input.technology = RangingDisplayPolicy.technologyLabel(data.getRangingTechnology());
                if (data.getDistance() != null) {
                    input.distanceMeters = data.getDistance().getMeasurement();
                    input.confidence = data.getDistance().getConfidence();
                }
                if (data.hasRssi()) input.rssi = data.getRssi();
                input.updatedAtMonoMs = SystemClock.elapsedRealtime();
                input.nowMonoMs = input.updatedAtMonoMs;
                listener.onResult(input);
            }

            @Override
            public void onStopped(android.ranging.RangingDevice peer, int technology) {
                requested = false;
                active = false;
                markStopped();
                state(false, "已停止：" + RangingDisplayPolicy.technologyLabel(technology));
            }

            @Override
            public void onClosed(int reason) {
                requested = false;
                active = false;
                markStopped();
                state(false, "会话已关闭：" + reasonLabel(reason));
            }
        }

        private void state(boolean active, String message) {
            if (listener != null) listener.onState(active, message);
        }

        private void markFailure() {
            // Api36 是每次 start 新建的内部实例；通过外层 gate 记录失败冷却。
            outerFailure();
        }

        private void markStopped() {
            outerStop();
        }

        private void outerFailure() {
            gate.recordFailure(SystemClock.elapsedRealtime());
        }

        private void outerStop() {
            gate.recordStop(SystemClock.elapsedRealtime());
        }

        private void fail(String message, boolean systemFailure) {
            requested = false;
            active = false;
            if (systemFailure) outerFailure();
            state(false, message);
            DiagnosticLog.event("Ranging", "UNAVAILABLE", "reason="
                    + (message == null ? "" : message.replace(' ', '_')));
        }

        private static String reasonLabel(int reason) {
            switch (reason) {
                case android.ranging.RangingSession.Callback.REASON_LOCAL_REQUEST: return "本地请求";
                case android.ranging.RangingSession.Callback.REASON_REMOTE_REQUEST: return "远端请求";
                case android.ranging.RangingSession.Callback.REASON_UNSUPPORTED: return "系统不支持";
                case android.ranging.RangingSession.Callback.REASON_SYSTEM_POLICY: return "系统策略";
                case android.ranging.RangingSession.Callback.REASON_NO_PEERS_FOUND: return "未找到车辆";
                default: return "未知(" + reason + ")";
            }
        }
    }
}
