package com.luca.geelykeyradar;

/**
 * 唯一车控安全门卫（纯 Java）。
 *
 * 统一收口自动车控与手动测试的总开关、插线禁控、行驶保护、蓝牙/官方端与身份完整性判断，
 * 消除 PassiveKeyService 与 KeyNotificationBridgeService 各自维护一套风控导致的漂移。
 */
final class SafetyGuard {

    enum Code {
        OK,
        INVALID_ACTION,
        SERVICE_DISABLED,
        CHARGING_BLOCKED,
        DRIVING_BLOCKED,
        BLUETOOTH_PERMISSION_MISSING,
        BLUETOOTH_OFF,
        OFFICIAL_APP_MISSING,
        IDENTITY_INCOMPLETE,
        AUTO_ACTION_DISABLED
    }

    static final class Input {
        PassiveKeyLogic.Action action = PassiveKeyLogic.Action.NONE;
        boolean manual;
        boolean serviceRunning;
        boolean serviceEnabled;
        boolean chargingBlocked;
        boolean driving;
        boolean bluetoothPermission;
        boolean bluetoothOn;
        boolean officialAppInstalled = true;
        String officialAppName = "官方 App";
        boolean identityComplete = true;
        boolean autoUnlockEnabled = true;
        boolean autoLockEnabled = true;
    }

    static final class Result {
        final boolean allowed;
        final Code code;
        final String reason;

        Result(boolean allowed, Code code, String reason) {
            this.allowed = allowed;
            this.code = code;
            this.reason = reason == null ? "" : reason;
        }
    }

    private SafetyGuard() {
    }

    /** 按统一优先级评估当前是否允许继续执行或排队该车控动作。 */
    static Result evaluate(Input in) {
        if (in == null || (in.action != PassiveKeyLogic.Action.UNLOCK
                && in.action != PassiveKeyLogic.Action.LOCK)) {
            return deny(Code.INVALID_ACTION, "无效动作");
        }
        if (!in.serviceRunning || !in.serviceEnabled) {
            return deny(Code.SERVICE_DISABLED, "服务总开关已关闭");
        }
        if (in.chargingBlocked) {
            return deny(Code.CHARGING_BLOCKED, "已插数据线/充电线，请拔线后测试");
        }
        if (in.driving) {
            return deny(Code.DRIVING_BLOCKED, "车辆行驶中，禁止操作车锁");
        }
        if (!in.bluetoothPermission) {
            return deny(Code.BLUETOOTH_PERMISSION_MISSING, "请先授予蓝牙权限");
        }
        if (!in.bluetoothOn) {
            return deny(Code.BLUETOOTH_OFF, "请先开启手机蓝牙");
        }
        if (!in.officialAppInstalled) {
            String name = in.officialAppName == null || in.officialAppName.trim().isEmpty()
                    ? "官方 App" : in.officialAppName.trim();
            return deny(Code.OFFICIAL_APP_MISSING, "请先安装" + name);
        }
        if (!in.manual) {
            if (!in.identityComplete) {
                return deny(Code.IDENTITY_INCOMPLETE, "本车身份尚未学习完成");
            }
            boolean actionEnabled = in.action == PassiveKeyLogic.Action.UNLOCK
                    ? in.autoUnlockEnabled : in.autoLockEnabled;
            if (!actionEnabled) {
                return deny(Code.AUTO_ACTION_DISABLED,
                        in.action == PassiveKeyLogic.Action.UNLOCK
                                ? "靠近自动解锁已关闭" : "远离自动上锁已关闭");
            }
        }
        return new Result(true, Code.OK, "");
    }

    private static Result deny(Code code, String reason) {
        return new Result(false, code, reason);
    }
}
