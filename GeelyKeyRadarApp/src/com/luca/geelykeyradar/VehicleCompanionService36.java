package com.luca.geelykeyradar;

import android.companion.DevicePresenceEvent;

/**
 * 只在 Android 16+ 启用的伴生设备服务。
 *
 * 独立类避免 Android 12–15 在加载旧服务时解析 API 36 的 DevicePresenceEvent，
 * 从而不触发 hidden API 拒绝。
 */
public final class VehicleCompanionService36 extends VehicleCompanionService {
    @Override
    public void onDevicePresenceEvent(DevicePresenceEvent event) {
        super.onDevicePresenceEvent(event);
        if (event == null) return;
        int code = event.getEvent();
        int associationId = event.getAssociationId();
        DiagnosticLog.event("Lifecycle", "COMPANION_PRESENCE_EVENT",
                "type=" + eventLabel(code) + " code=" + code
                        + " association_id=" + associationId);
        if (code == DevicePresenceEvent.EVENT_BLE_APPEARED
                || code == DevicePresenceEvent.EVENT_BT_CONNECTED) {
            CompanionDeviceSupport.recordPresence(this, true, "");
            wakeOnce();
        } else if (code == DevicePresenceEvent.EVENT_BLE_DISAPPEARED
                || code == DevicePresenceEvent.EVENT_BT_DISCONNECTED) {
            CompanionDeviceSupport.recordPresence(this, false, "");
        }
    }

    private static String eventLabel(int code) {
        switch (code) {
            case DevicePresenceEvent.EVENT_BLE_APPEARED: return "BLE_APPEARED";
            case DevicePresenceEvent.EVENT_BLE_DISAPPEARED: return "BLE_DISAPPEARED";
            case DevicePresenceEvent.EVENT_BT_CONNECTED: return "BT_CONNECTED";
            case DevicePresenceEvent.EVENT_BT_DISCONNECTED: return "BT_DISCONNECTED";
            case DevicePresenceEvent.EVENT_SELF_MANAGED_APPEARED: return "SELF_MANAGED_APPEARED";
            case DevicePresenceEvent.EVENT_SELF_MANAGED_DISAPPEARED: return "SELF_MANAGED_DISAPPEARED";
            default: return "UNKNOWN";
        }
    }
}
