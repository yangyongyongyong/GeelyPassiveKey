package com.luca.geelykeyradar;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;
import android.content.Context;

import java.util.UUID;

/**
 * GATT 连接态 RSSI 与 DK1.5 鉴权观察 Android 控制器。
 *
 * 收拢 {@link BluetoothGatt} 句柄生命周期、连接超时、周期 RSSI 轮询与官方通知特征只读观察，
 * 将所有阶段状态与过期/回声校验委托给纯 Java 状态机 {@link GattSessionState}。
 */
final class GattSessionController {

    private static final String AUTH_SERVICE_UUID = "02362aff-cf3a-11e1-efde-0002a5d5c51b";
    private static final String AUTH_NOTIFY_UUID = "02362a13-cf3a-11e1-efde-0002a5d5c51b";
    private static final String CCCD_UUID = "00002902-0000-1000-8000-00805f9b34fb";

    interface Host {
        boolean isServiceRunning();

        boolean isServiceEnabled();

        boolean isOfficialConnected();

        boolean isDriving(long nowMs);

        boolean isPowerSaveEnabled();

        boolean isTry2mPhy();

        boolean isAutoUnlock();

        boolean hasCompleteIdentity();

        float unlockDbm();

        int lastRawRssi();

        long lastSampleAtMs();

        String lastSource();

        boolean hasPendingLockDispatch();

        boolean hasPendingUnlockDispatch();

        BluetoothAdapter bluetoothAdapter();

        BluetoothDevice lastObservedCarDevice();

        GeelyAdvertisement lastWakeAttemptAd();

        GeelyAdvertisement currentAd();

        VehicleIdentity identity();

        VehicleTargetSelector<GeelyAdvertisement> targetSelector();

        VehicleWakeGate<GeelyAdvertisement> wakeGate();

        String resolveGattAddress();

        void onFreshGattRssi(int rssi, GeelyAdvertisement ad);

        void onSignalLost(long nowMs);

        void onCancelPendingControl(String reason);

        void onAuthSuccess(String address, long nowMs);

        void onNativeApproachLock();

        void onTraceStage(UnlockTrace.Stage stage, String detail);

        void onAppendLog(String message);

        void onAppendDiagnostic(String message);

        void onUpdateNotification(boolean force);
    }

    private final Context context;
    private final Handler handler;
    private final DiagnosticCounters diagnostics;
    private final Host host;
    private final GattSessionState state = new GattSessionState();

    private volatile BluetoothGatt activeGatt;
    private BluetoothDevice pendingAuthObserverDevice;
    private long pendingAuthObserverScheduledAtMs;
    private boolean pendingAuthObserverYielded;

    private final Runnable connectTimeoutRunnable = new Runnable() {
        /** 只终止本应用的超时挂载，保留官方连接状态供下一轮恢复。 */
        @Override
        public void run() {
            if (activeGatt != null && !state.isConnected()) {
                DiagnosticLog.event("Gatt", "CONNECT_TIMEOUT", diagnostic(SystemClock.elapsedRealtime()));
                close("3.5s 未连上已建立的 ACL，释放连接尝试");
            }
        }
    };

    private final Runnable authObserverStartRunnable = new Runnable() {
        /** 延迟期满后复查是否仍应避让官方鉴权，确认安全才启动旁路通知观察。 */
        @Override
        public void run() {
            BluetoothDevice dev = pendingAuthObserverDevice;
            pendingAuthObserverDevice = null;
            if (dev == null || !host.isServiceRunning() || !host.isServiceEnabled()) return;
            if (host.isOfficialConnected()) {
                DiagnosticLog.detail("Gatt", "AUTH_OBSERVE_SKIPPED", "reason=official_connected");
                return;
            }
            long now = SystemClock.elapsedRealtime();
            if (!pendingAuthObserverYielded) {
                AuthObserverPolicy.Decision recheck = decideAuthObserverForDevice(dev, now);
                if (recheck.reason == AuthObserverPolicy.Reason.YIELD_TO_OFFICIAL_AUTH) {
                    long elapsed = pendingAuthObserverScheduledAtMs > 0L
                            ? Math.max(0L, now - pendingAuthObserverScheduledAtMs) : 0L;
                    long remaining = Math.max(0L, recheck.delayMs - elapsed);
                    if (remaining > 50L) {
                        pendingAuthObserverDevice = dev;
                        pendingAuthObserverYielded = true;
                        handler.postDelayed(this, remaining);
                        DiagnosticLog.detail("Gatt", "AUTH_OBSERVE_DEFERRED", "remaining_ms=" + remaining
                                + " addr_id=" + DiagnosticLog.fingerprint(safeDeviceAddress(dev)));
                        return;
                    }
                }
            }
            maybeStartAuthObserver(dev, now);
        }
    };

    private final Runnable authObservationTimeoutRunnable = new Runnable() {
        /** 超时只结束实验性观察，不伪造鉴权成功或车控资格。 */
        @Override
        public void run() {
            if (!state.isAuthObserving() || state.isAuthSuccessObserved() || host.isOfficialConnected()) return;
            DiagnosticLog.event("Gatt", "AUTH_OBSERVE_TIMEOUT", "age_ms="
                    + age(SystemClock.elapsedRealtime(), state.authStartedAtMs())
                    + " addr_id=" + DiagnosticLog.fingerprint(state.authAddress()));
            clearAuthObservation("observe_timeout", false);
            close("鉴权观察超时");
        }
    };

    private final Runnable rssiPollRunnable = new Runnable() {
        /** 每五百毫秒至多一个在途读取，防止重复轮询制造虚假的连续样本。 */
        @Override
        public void run() {
            if (!host.isServiceEnabled() || activeGatt == null || !state.isConnected()) return;
            long now = SystemClock.elapsedRealtime();
            if (!state.isReadPending()) {
                try {
                    diagnostics.increment("gatt_read_requests");
                    state.beginReadRequest(now);
                    boolean queued = activeGatt.readRemoteRssi();
                    state.setReadPending(queued);
                    if (!queued) diagnostics.increment("gatt_read_request_rejected");
                } catch (Throwable error) {
                    state.setReadPending(false);
                    diagnostics.increment("gatt_read_request_exception");
                    DiagnosticLog.bridgeError("Gatt", "READ_REQUEST_EXCEPTION", error);
                    host.onAppendDiagnostic("请求 RSSI 失败: " + error.getClass().getSimpleName());
                }
            }
            handler.postDelayed(this,
                    PowerSavePolicy.gattPollIntervalMs(host.isPowerSaveEnabled(), host.isDriving(now)));
        }
    };

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        /** 只接收当前 GATT 实例的状态，迟到的旧通道断连不能关闭新通道。 */
        @Override
        public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
            if (gatt != activeGatt || !host.isServiceEnabled() || !host.isServiceRunning()) {
                diagnostics.increment("gatt_old_state_callback");
                return;
            }
            state.recordStatus(status);
            DiagnosticLog.event("Gatt", "STATE_CALLBACK", "new_state=" + newState + " status=" + status
                    + " " + diagnostic(SystemClock.elapsedRealtime()));
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                handler.removeCallbacks(connectTimeoutRunnable);
                state.onConnected(status);
                host.onTraceStage(UnlockTrace.Stage.GATT_CONNECTED,
                        "status=" + status + " auth=" + state.isAuthObserving());
                if (!state.isAuthObserving() && host.isOfficialConnected()) {
                    configureLatency(gatt, "rssi");
                }
                if (state.isAuthObserving() && !host.isOfficialConnected()) {
                    boolean discovering = gatt.discoverServices();
                    DiagnosticLog.event("Gatt", "AUTH_OBSERVE_CONNECTED", "discover=" + discovering
                            + " addr_id=" + DiagnosticLog.fingerprint(state.authAddress()));
                    host.onAppendLog("已挂载官方鉴权观察通道，等待cmdId=5");
                    host.onUpdateNotification(true);
                    return;
                }
                host.onAppendLog("✓ 已挂载车机 ACL，开始读取连接态 RSSI");
                handler.removeCallbacks(rssiPollRunnable);
                handler.post(rssiPollRunnable);
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                handler.removeCallbacks(connectTimeoutRunnable);
                handler.removeCallbacks(rssiPollRunnable);
                if (KeyNotificationBridgeService.isGeelyBleConnected()) {
                    host.onSignalLost(SystemClock.elapsedRealtime());
                }
                if (host.hasPendingLockDispatch()) {
                    host.onCancelPendingControl("GATT 测距连接断开");
                }
                clearAuthObservation("gatt_disconnected", false);
                close("GATT 连接断开，status=" + status);
            }
            host.onUpdateNotification(true);
        }

        /** 记录 2M PHY 协商结果，供后续性能排查使用。 */
        @Override
        public void onPhyUpdate(BluetoothGatt gatt, int txPhy, int rxPhy, int status) {
            if (gatt != activeGatt) return;
            DiagnosticLog.event("Gatt", "PHY_UPDATE", "tx=" + txPhy + " rx=" + rxPhy
                    + " status=" + status + " requested_2m=" + host.isTry2mPhy());
        }

        /** 服务发现后只开启官方通知特征，不读取或写入鉴权凭证。 */
        @Override
        public void onServicesDiscovered(BluetoothGatt gatt, int status) {
            if (gatt != activeGatt || !state.isAuthObserving()) return;
            host.onTraceStage(UnlockTrace.Stage.SERVICES_DISCOVERED, "status=" + status);
            if (status != BluetoothGatt.GATT_SUCCESS) {
                DiagnosticLog.event("Gatt", "AUTH_SERVICE_DISCOVERY_FAILED", "status=" + status);
                clearAuthObservation("discovery_failed", false);
                close("鉴权服务发现失败");
                return;
            }
            enableAuthObserverNotify(gatt);
        }

        /** CCCD写入成功后才认为观察通道真正可用。 */
        @Override
        public void onDescriptorWrite(BluetoothGatt gatt, BluetoothGattDescriptor descriptor, int status) {
            if (gatt != activeGatt || !state.isAuthObserving() || descriptor == null
                    || !UUID.fromString(CCCD_UUID).equals(descriptor.getUuid())) return;
            boolean ready = status == BluetoothGatt.GATT_SUCCESS;
            state.onAuthNotifyReady(ready);
            if (ready) {
                host.onTraceStage(UnlockTrace.Stage.NOTIFY_READY, "status=" + status);
            }
            DiagnosticLog.event("Gatt", ready ? "AUTH_OBSERVER_READY" : "AUTH_CCCD_WRITE_FAILED",
                    "status=" + status + " addr_id=" + DiagnosticLog.fingerprint(state.authAddress()));
        }

        /** 只解析明文头cmdId，payload不落盘、不参与身份或车控编码。 */
        @Override
        public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
            if (gatt != activeGatt || characteristic == null
                    || !UUID.fromString(AUTH_NOTIFY_UUID).equals(characteristic.getUuid())) return;
            handleKeyNotifyFrame(gatt, characteristic.getValue(), SystemClock.elapsedRealtime());
        }

        /** Android 13+新增带value重载，必须同样处理，否则新系统永远看不到鉴权帧。 */
        @Override
        public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, byte[] value) {
            if (gatt != activeGatt || characteristic == null
                    || !UUID.fromString(AUTH_NOTIFY_UUID).equals(characteristic.getUuid())) return;
            handleKeyNotifyFrame(gatt, value, SystemClock.elapsedRealtime());
        }

        /** 读取成功并且仍属于当前通道时才提交新鲜样本。 */
        @Override
        public void onReadRemoteRssi(BluetoothGatt gatt, int rssi, int status) {
            diagnostics.increment("gatt_read_callbacks");
            long now = SystemClock.elapsedRealtime();
            GattSessionState.ReadOutcome outcome = state.onReadResponse(
                    gatt == activeGatt, host.isServiceEnabled() && host.isServiceRunning(),
                    status, rssi, status == BluetoothGatt.GATT_SUCCESS, now);
            if (outcome == GattSessionState.ReadOutcome.IGNORED) {
                diagnostics.increment("gatt_read_ignored");
                return;
            }
            if (outcome == GattSessionState.ReadOutcome.STALE) {
                diagnostics.increment("gatt_read_stale");
                return;
            }
            if (outcome == GattSessionState.ReadOutcome.SUCCESS) {
                diagnostics.increment("gatt_read_success");
                host.onFreshGattRssi(rssi, host.currentAd());
            } else {
                diagnostics.increment("gatt_read_error");
                host.onAppendDiagnostic("RSSI 读取失败，status=" + status + "，保持样本过期检查");
            }
        }
    };

    /** 构造 GATT 会话控制器，绑定上下文、主线程 Handler 与统计计数器。 */
    GattSessionController(Context context, Handler handler, DiagnosticCounters diagnostics, Host host) {
        this.context = context.getApplicationContext();
        this.handler = handler;
        this.diagnostics = diagnostics;
        this.host = host;
    }

    /** 近场解锁优先让官方完成 V2 鉴权；弱信号/未学习车辆保留原有观察兜底。 */
    void scheduleAuthObserver(BluetoothDevice device) {
        handler.removeCallbacks(authObserverStartRunnable);
        pendingAuthObserverDevice = device;
        pendingAuthObserverScheduledAtMs = 0L;
        pendingAuthObserverYielded = false;
        if (device == null || host.isOfficialConnected() || state.isAuthSuccessObserved() || activeGatt != null) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        String addr = safeDeviceAddress(device);
        int peerRssi = peerAdRssiForAuth(addr, now);
        int effectiveRaw = AuthObserverPolicy.effectiveRssi(
                host.lastRawRssi(), age(now, host.lastSampleAtMs()),
                peerRssi, peerAdAgeMsForAuth(addr, now));
        AuthObserverPolicy.Decision decision = AuthObserverPolicy.decide(
                host.hasCompleteIdentity(), host.isAutoUnlock(), effectiveRaw, host.unlockDbm());
        pendingAuthObserverScheduledAtMs = now;
        pendingAuthObserverYielded = decision.reason == AuthObserverPolicy.Reason.YIELD_TO_OFFICIAL_AUTH;
        handler.postDelayed(authObserverStartRunnable, decision.delayMs);
        DiagnosticLog.detail("Gatt", "AUTH_OBSERVE_SCHEDULED", "delay_ms=" + decision.delayMs
                + " reason=" + decision.reason + " raw=" + effectiveRaw
                + " last_raw=" + host.lastRawRssi() + " peer_rssi=" + peerRssi
                + " unlock_dbm=" + host.unlockDbm() + " addr_id="
                + DiagnosticLog.fingerprint(addr));
    }

    /** 清理提前观察状态；仅在ACL/蓝牙/身份真正失效时清除全局鉴权就绪。 */
    void clearAuthObservation(String reason, boolean clearReady) {
        handler.removeCallbacks(authObserverStartRunnable);
        pendingAuthObserverDevice = null;
        handler.removeCallbacks(authObservationTimeoutRunnable);
        boolean wasActive = state.clearAuthObservation();
        if (clearReady) KeyNotificationBridgeService.markGattAuthReady(false);
        if (wasActive) {
            DiagnosticLog.event("Gatt", "AUTH_OBSERVE_CLEAR", "reason=" + reason
                    + " clear_ready=" + clearReady);
        }
    }

    /** 新唤醒会话重置鉴权观察并清零单次成功标志。 */
    void onNewWakeSession() {
        clearAuthObservation("new_wake_session", true);
        state.resetAuthSuccessFlag();
    }

    /** 官方就绪时清零重连冷却，并把已挂载的鉴权观察通道直接晋升为 RSSI 轮询。 */
    void onOfficialConnected() {
        state.resetAttemptCooldown();
        promoteToRssi();
    }

    /** 官方断连时立即解除冷却限制并关闭当前通道。 */
    void onOfficialDisconnected() {
        state.resetAttemptCooldown();
        close("银河蓝牙已断开");
    }

    /** 底层 ACL 断开时清理关联的观察会话与通道。 */
    void onAclDisconnected(String addr) {
        if (addr != null && addr.equalsIgnoreCase(state.authAddress())) {
            clearAuthObservation("acl_disconnected", true);
        }
        close("底层 ACL 断开");
    }

    /** 仅在官方鉴权完成且用户开启实验开关时尝试 2M PHY。 */
    void configureLatency(BluetoothGatt gatt, String reason) {
        if (gatt == null) return;
        BluetoothAdapter adapter = host.bluetoothAdapter();
        if (!host.isTry2mPhy() || Build.VERSION.SDK_INT < 26 || adapter == null) return;
        try {
            if (!adapter.isLe2MPhySupported()) return;
            gatt.setPreferredPhy(BluetoothDevice.PHY_LE_2M_MASK,
                    BluetoothDevice.PHY_LE_2M_MASK, BluetoothDevice.PHY_OPTION_NO_PREFERRED);
            DiagnosticLog.event("Gatt", "PHY_2M_REQUEST", "reason=" + reason);
        } catch (Throwable error) {
            DiagnosticLog.bridgeError("Gatt", "PHY_2M_REQUEST_ERROR", error);
        }
    }

    /** 仅当之前请求过 HIGH 连接优先级时才恢复平衡参数，避免无意义链路参数协商。 */
    void relaxPriority(String reason) {
        if (!"HIGH".equals(state.lastPriority())) return;
        BluetoothGatt gatt = activeGatt;
        if (gatt == null || !state.isConnected()) return;
        try {
            gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_BALANCED);
            state.setLastPriority("BALANCED");
            DiagnosticLog.event("Gatt", "PRIORITY_REQUEST", "priority=BALANCED reason=" + reason);
        } catch (Throwable ignored) {
        }
    }

    /** 官方就绪后共享已有连接，每条通道仅保留一个 RSSI 读取循环。 */
    void ensureAttached(long now) {
        if (!host.isServiceEnabled()) return;
        BluetoothAdapter adapter = host.bluetoothAdapter();
        if (adapter == null || !adapter.isEnabled()) return;
        if (activeGatt != null) {
            if (state.isRssiStalled(now)) {
                host.onAppendLog("连接态 RSSI 已停更，重建测距通道");
                boolean freshBroadcast = host.lastSampleAtMs() > 0L
                        && (now - host.lastSampleAtMs()) <= PassiveKeyLogic.SIGNAL_STALE_MS
                        && host.lastSource().startsWith("广播");
                if (!freshBroadcast) host.onSignalLost(now);
                // 新鲜广播已经证明人仍在车旁时，重建 GATT 不能把合格的解锁请求一起取消。
                // 上锁必须依赖连接态连续远场，没有新鲜 GATT 样本始终撤销。
                if (host.hasPendingLockDispatch()
                        || (host.hasPendingUnlockDispatch() && !freshBroadcast)) {
                    host.onCancelPendingControl(freshBroadcast ? "连接态信号停更，等待重建" : "连接态信号停更");
                }
                close("测距回调超时");
            }
            return;
        }
        if (state.isConnectRetryCooling(now)) return;
        if (!host.isOfficialConnected()) return;
        if (host.wakeGate().needsVerifiedEarlyPeer()) return;
        if (!host.hasCompleteIdentity()) return;

        String address = host.resolveGattAddress();
        BluetoothDevice device = null;
        BluetoothDevice observedDevice = host.lastObservedCarDevice();
        if (observedDevice != null
                && (address.isEmpty() || address.equalsIgnoreCase(observedDevice.getAddress()))) {
            device = observedDevice;
            address = device.getAddress();
        }
        if (device == null) {
            if (address.isEmpty() || !BluetoothAdapter.checkBluetoothAddress(address)) return;
            device = adapter.getRemoteDevice(address);
        }
        try {
            int attempt = state.beginRssiConnect(address, now);
            DiagnosticLog.event("Gatt", "CONNECT_START", "attempt_id=" + attempt
                    + " addr_id=" + DiagnosticLog.fingerprint(address) + " " + diagnostic(now));
            activeGatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE,
                    BluetoothDevice.PHY_LE_1M_MASK, handler);
            if (activeGatt == null) {
                state.resetToIdleWithoutCloseEcho();
                host.onAppendLog("系统未创建 GATT 测距通道，稍后重试");
                return;
            }
            handler.removeCallbacks(connectTimeoutRunnable);
            handler.postDelayed(connectTimeoutRunnable, GattSessionState.CONNECT_TIMEOUT_MS);
            host.onAppendLog("挂载连接态 RSSI 读取通道: " + address);
        } catch (Throwable t) {
            state.resetToIdleWithoutCloseEcho();
            DiagnosticLog.bridgeError("Gatt", "CONNECT_EXCEPTION", t);
            host.onAppendLog("挂载 GATT RSSI 通道失败: " + t.getMessage());
        }
    }

    /** 先清除当前引用再关闭通道，拒绝其后到达的旧回调。 */
    void close(String reason) {
        if (state.isAuthObserving()) clearAuthObservation(reason, false);
        long now = SystemClock.elapsedRealtime();
        if (activeGatt != null) {
            DiagnosticLog.event("Gatt", "CLOSE", "reason=" + reason + " " + diagnostic(now));
        }
        handler.removeCallbacks(connectTimeoutRunnable);
        handler.removeCallbacks(rssiPollRunnable);
        state.onClose(now);
        BluetoothGatt closingGatt = activeGatt;
        activeGatt = null;
        if (closingGatt != null) {
            try {
                closingGatt.disconnect();
            } catch (Throwable ignored) {
            }
            try {
                closingGatt.close();
            } catch (Throwable ignored) {
            }
        }
        if (closingGatt != null && reason != null && !reason.isEmpty()) {
            host.onAppendLog("关闭 GATT: " + reason);
        }
    }

    /** 返回当前是否已建立 GATT 连接。 */
    boolean isConnected() {
        return state.isConnected();
    }

    /** 返回连接态 RSSI 样本是否新鲜。 */
    boolean isRssiFresh(long nowMs) {
        return state.isRssiFresh(nowMs);
    }

    /** 判断系统广播是否为本应用刚关闭 GATT 的回声。 */
    boolean shouldBypassSelfEcho(String addr, long nowMs) {
        return state.shouldBypassSelfEcho(addr, nowMs);
    }

    /** 返回当前连接优先级标签。 */
    String lastPriority() {
        return state.lastPriority();
    }

    /** 返回鉴权观察阶段标签供 UI 展示。 */
    String authObserverLabel() {
        return state.authObserverLabel();
    }

    /** 返回当前连接目标设备；未连接时为 null。 */
    BluetoothDevice connectedDevice() {
        BluetoothGatt gatt = activeGatt;
        return gatt != null && state.isConnected() ? gatt.getDevice() : null;
    }

    /** 返回供兼容性抓包使用的在途 GATT 句柄。 */
    BluetoothGatt activeGattForCapture() {
        return activeGatt;
    }

    /** 输出与既有日志兼容的 GATT 诊断字段。 */
    String diagnostic(long nowMs) {
        return state.diagnostic(activeGatt != null, DiagnosticLog.fingerprint(state.lastSelfAddress()), nowMs);
    }

    /** 根据当前信号与学习状态决定是否避让官方 V2 鉴权。 */
    private AuthObserverPolicy.Decision decideAuthObserverForDevice(BluetoothDevice device, long now) {
        String addr = safeDeviceAddress(device);
        int peerRssi = peerAdRssiForAuth(addr, now);
        int effectiveRaw = AuthObserverPolicy.effectiveRssi(
                host.lastRawRssi(), age(now, host.lastSampleAtMs()),
                peerRssi, peerAdAgeMsForAuth(addr, now));
        return AuthObserverPolicy.decide(host.hasCompleteIdentity(), host.isAutoUnlock(), effectiveRaw, host.unlockDbm());
    }

    /** 读取候选目标最近一次广播 RSSI，供避让窗口评估使用。 */
    private int peerAdRssiForAuth(String addr, long now) {
        GeelyAdvertisement evidence = peerEvidenceForAuth(addr, now);
        return evidence != null ? evidence.rssi : -127;
    }

    /** 读取候选目标最近一次广播年龄。 */
    private long peerAdAgeMsForAuth(String addr, long now) {
        GeelyAdvertisement evidence = peerEvidenceForAuth(addr, now);
        return evidence != null ? age(now, evidence.seenAtMs) : -1L;
    }

    /** 优先从目标选择器取证，缺失时回退最近唤醒广播。 */
    private GeelyAdvertisement peerEvidenceForAuth(String addr, long now) {
        GeelyAdvertisement evidence = !addr.isEmpty() ? host.targetSelector().evidenceFor(addr, now) : null;
        GeelyAdvertisement wakeAd = host.lastWakeAttemptAd();
        if (evidence == null && !addr.isEmpty() && wakeAd != null
                && addr.equalsIgnoreCase(wakeAd.address)) {
            evidence = wakeAd;
        }
        return evidence;
    }

    /** 安全读取蓝牙设备 MAC，避免权限受限时抛异常。 */
    private static String safeDeviceAddress(BluetoothDevice device) {
        if (device == null) return "";
        try {
            return device.getAddress();
        } catch (SecurityException denied) {
            return "";
        }
    }

    /** ACL 已到且存在单在途目标时，提前挂载官方通知特征做只读鉴权观察。 */
    private void maybeStartAuthObserver(BluetoothDevice device, long now) {
        if (device == null || host.isOfficialConnected() || state.isAuthSuccessObserved() || activeGatt != null) {
            return;
        }
        String address = device.getAddress();
        String active = host.wakeGate().activeAddress();
        VehicleIdentity identity = host.identity();
        boolean learnedAddress = identity != null && address.equalsIgnoreCase(identity.address);
        if (!address.equalsIgnoreCase(active) && !learnedAddress) return;
        if (!address.equalsIgnoreCase(active) && !host.wakeGate().hasRecentAclHandshake(address, now)) return;
        try {
            int attempt = state.beginAuthObserve(address, now);
            host.onTraceStage(UnlockTrace.Stage.GATT_CONNECT, "attempt=" + attempt);
            activeGatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE,
                    BluetoothDevice.PHY_LE_1M_MASK, handler);
            if (activeGatt == null) {
                clearAuthObservation("connect_null", false);
                state.resetToIdleWithoutCloseEcho();
                return;
            }
            handler.removeCallbacks(authObservationTimeoutRunnable);
            handler.postDelayed(authObservationTimeoutRunnable, GattSessionState.AUTH_OBSERVE_TIMEOUT_MS);
            DiagnosticLog.event("Gatt", "AUTH_OBSERVE_START", "attempt_id=" + attempt
                    + " addr_id=" + DiagnosticLog.fingerprint(address));
        } catch (Throwable error) {
            DiagnosticLog.bridgeError("Gatt", "AUTH_OBSERVE_CONNECT_ERROR", error);
            clearAuthObservation("connect_error", false);
            state.resetToIdleWithoutCloseEcho();
        }
    }

    /** 在官方通知特征写入 CCCD，只开启通知观察，不写任何车控数据。 */
    private boolean enableAuthObserverNotify(BluetoothGatt gatt) {
        BluetoothGattService service = gatt.getService(UUID.fromString(AUTH_SERVICE_UUID));
        BluetoothGattCharacteristic notify = service == null
                ? null : service.getCharacteristic(UUID.fromString(AUTH_NOTIFY_UUID));
        if (notify == null) {
            DiagnosticLog.event("Gatt", "AUTH_NOTIFY_MISSING", "addr_id="
                    + DiagnosticLog.fingerprint(state.authAddress()));
            return false;
        }
        boolean local = gatt.setCharacteristicNotification(notify, true);
        BluetoothGattDescriptor descriptor = notify.getDescriptor(UUID.fromString(CCCD_UUID));
        byte[] cccdValue = (notify.getProperties() & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                ? BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                : BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
        boolean write = false;
        if (descriptor != null) {
            if (Build.VERSION.SDK_INT >= 33) {
                write = gatt.writeDescriptor(descriptor, cccdValue)
                        == BluetoothStatusCodes.SUCCESS;
            } else {
                descriptor.setValue(cccdValue);
                write = gatt.writeDescriptor(descriptor);
            }
        }
        DiagnosticLog.event("Gatt", "AUTH_NOTIFY_ENABLE", "local=" + local + " cccd_write=" + write
                + " addr_id=" + DiagnosticLog.fingerprint(state.authAddress()));
        return local && write;
    }

    /** 解析 DK1.5 通知头：cmdId=5 确认鉴权，cmdId=0x0159 识别车机原生 PE 误锁。 */
    private void handleKeyNotifyFrame(BluetoothGatt gatt, byte[] value, long now) {
        GattAuthFrameParser.Frame frame = GattAuthFrameParser.parse(value);
        if (frame == null || gatt != activeGatt) return;
        boolean approachNotice = frame.isApproachLockNotice();
        state.onNotifyFrame(frame.cmdId, approachNotice, now);
        diagnostics.increment("gatt_notify_frames");

        if (approachNotice) {
            DiagnosticLog.event("Gatt", "NATIVE_APPROACH_LOCK_NOTICE", "cmd_id=" + frame.cmdId
                    + " seq=" + frame.sequence + " len=" + frame.length
                    + " addr_id=" + DiagnosticLog.fingerprint(gatt.getDevice().getAddress()));
            handler.post(host::onNativeApproachLock);
            return;
        }

        DiagnosticLog.detail("Gatt", "AUTH_FRAME", "cmd_id=" + frame.cmdId + " seq=" + frame.sequence
                + " len=" + frame.length + " addr_id=" + DiagnosticLog.fingerprint(state.authAddress()));
        if (!frame.isDk15AuthSuccess()) return;
        String address = gatt.getDevice().getAddress();
        if (!state.canAcceptAuthSuccess(address)) return;

        state.onAuthSuccess(now);
        host.onTraceStage(UnlockTrace.Stage.AUTH_CMD5, "cmd=5");
        handler.removeCallbacks(authObservationTimeoutRunnable);
        KeyNotificationBridgeService.markGattAuthReady(true);
        KeyNotificationBridgeService.requestFastRescan(context, KeyNotificationBridgeService.FAST_RESCAN_WINDOW_MS);
        DiagnosticLog.event("Gatt", "AUTH_SUCCESS_OBSERVED", "cmd_id=" + frame.cmdId
                + " addr_id=" + DiagnosticLog.fingerprint(address)
                + " since_acl_ms=" + age(now, state.authStartedAtMs()));
        promoteToRssi();
        host.onAuthSuccess(address, now);
    }

    /** 官方通知或 GATT 鉴权任一先就绪时，复用同一客户端切换到 RSSI 轮询。 */
    private void promoteToRssi() {
        handler.removeCallbacks(authObserverStartRunnable);
        pendingAuthObserverDevice = null;
        handler.removeCallbacks(authObservationTimeoutRunnable);
        state.promoteToRssi(SystemClock.elapsedRealtime());
        if (activeGatt == null || !state.isConnected()) return;
        handler.removeCallbacks(rssiPollRunnable);
        handler.post(rssiPollRunnable);
    }

    /** 计算单调时间间隔，未观测到起点时返回 -1。 */
    private static long age(long nowMs, long observedAtMs) {
        return observedAtMs <= 0L || nowMs < observedAtMs ? -1L : (nowMs - observedAtMs);
    }
}
