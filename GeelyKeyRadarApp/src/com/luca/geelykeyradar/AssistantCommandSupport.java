package com.luca.geelykeyradar;

import android.content.Context;

/** 把实时服务状态映射为助手安全策略输入，界面与 App Function 共用同一套判断。 */
final class AssistantCommandSupport {
    static final long NEAR_SAMPLE_MAX_AGE_MS = 15_000L;

    private AssistantCommandSupport() {
    }

    static AssistantCommandPolicy.State state(PassiveKeyService service,
                                              PassiveKeyService.Status status,
                                              Context context) {
        AssistantCommandPolicy.State state = new AssistantCommandPolicy.State();
        state.serviceRunning = service != null && status != null && status.running;
        state.serviceEnabled = status != null
                ? status.serviceEnabled
                : (context != null && new VehicleIdentityStore(context).isServiceEnabled());
        state.bluetoothOn = status != null && status.bluetoothOn;
        state.driving = status != null && status.driving;
        state.chargingBlocked = status != null && status.wiredCharging && status.blockWhenCharging;
        state.officialConnected = status != null && (status.geelyConnected || status.gattConnected);
        state.rssi = status != null ? status.rssi : Integer.MIN_VALUE;
        state.sampleAgeMs = status != null ? status.lastSampleAgeMs : -1L;
        state.nearVehicle = status != null && status.lastSampleAgeMs >= 0L
                && status.lastSampleAgeMs <= NEAR_SAMPLE_MAX_AGE_MS && status.rssi > -127;
        return state;
    }

    /** 只执行允许的动作；解锁永远返回需要用户确认，不在此静默发送。 */
    static String execute(PassiveKeyService service, AssistantCommandPolicy.Command command,
                          Context context) {
        if (command == AssistantCommandPolicy.Command.STATUS) {
            return "状态查询不需要执行车控";
        }
        if (service == null) return "无感服务未运行，请先打开吉利无感钥匙";
        PassiveKeyService.Status status = service.getStatus();
        AssistantCommandPolicy.State state = state(service, status, context);
        AssistantCommandPolicy.Decision decision =
                AssistantCommandPolicy.decide(command, state);
        if (decision == AssistantCommandPolicy.Decision.DENY) {
            return "未执行：" + AssistantCommandPolicy.reason(command, state);
        }
        if (command == AssistantCommandPolicy.Command.UNLOCK) {
            return "解锁需要用户在确认页再次点击";
        }
        return service.requestManualControl(PassiveKeyLogic.Action.LOCK);
    }

    static String statusText(PassiveKeyService service, PassiveKeyService.Status status,
                             Context context) {
        if (status == null) {
            VehicleIdentity identity = context == null
                    ? null : new VehicleIdentityStore(context).load();
            return "无感服务未运行；车辆="
                    + (identity == null ? "未选择" : identity.displayName());
        }
        return "车辆=" + (status.vehicleName.isEmpty() ? "未选择" : status.vehicleName)
                + " 状态=" + status.zone
                + " RSSI=" + status.rssi
                + " 信号年龄=" + status.lastSampleAgeMs + "ms"
                + " 官方钥匙=" + (status.geelyConnected || status.gattConnected)
                + " 行驶=" + status.driving
                + " 插线=" + status.wiredCharging
                + " 服务=" + status.running;
    }
}
