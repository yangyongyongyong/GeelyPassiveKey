package com.luca.geelykeyradar;

import java.util.Locale;

/**
 * 语音助手 / 自动化工具发起车控时的统一安全策略（纯 Java）。
 *
 * 原则：
 * - 状态查询永远允许；
 * - 上锁可以执行，但仍受服务、蓝牙、行车与插线禁控约束；
 * - 解锁永远不能静默执行，必须在车旁并由用户再次确认。
 */
final class AssistantCommandPolicy {
    enum Command { STATUS, LOCK, UNLOCK }

    enum Decision { ALLOW, CONFIRM, DENY }

    static final class State {
        boolean serviceRunning = true;
        boolean serviceEnabled = true;
        boolean bluetoothOn = true;
        boolean officialConnected;
        boolean driving;
        boolean chargingBlocked;
        boolean nearVehicle;
        int rssi = Integer.MIN_VALUE;
        long sampleAgeMs = -1L;
    }

    private AssistantCommandPolicy() {
    }

    static Command parse(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (value.contains("unlock") || value.contains("解锁")) return Command.UNLOCK;
        if (value.contains("lock") || value.contains("上锁") || value.contains("闭锁")) return Command.LOCK;
        return Command.STATUS;
    }

    static Decision decide(Command command, State state) {
        State value = state == null ? new State() : state;
        if (command == null) return Decision.DENY;
        if (command == Command.STATUS) return Decision.ALLOW;
        if (!value.serviceRunning || !value.serviceEnabled) return Decision.DENY;
        if (!value.bluetoothOn) return Decision.DENY;
        if (value.driving) return Decision.DENY;
        if (value.chargingBlocked) return Decision.DENY;
        if (command == Command.LOCK) return Decision.ALLOW;
        if (!value.nearVehicle) return Decision.DENY;
        // 再近、再可信也不静默解锁；必须由用户在确认页点击一次。
        return Decision.CONFIRM;
    }

    static String reason(Command command, State state) {
        State value = state == null ? new State() : state;
        if (command == null) return "未指定操作";
        if (command == Command.STATUS) return "只读查询，不会操作车辆";
        if (!value.serviceRunning) return "无感服务未运行，请先打开吉利无感钥匙";
        if (!value.serviceEnabled) return "无感服务总开关已关闭";
        if (!value.bluetoothOn) return "手机蓝牙未开启";
        if (value.driving) return "车辆行驶中，禁止操作车锁";
        if (value.chargingBlocked) return "手机已插线充电，禁控保护中；拔线后再试";
        if (command == Command.LOCK) return "将通过官方 App 发送上锁指令";
        if (!value.nearVehicle) {
            return "未检测到车辆近场信号（当前 "
                    + (value.rssi == Integer.MIN_VALUE ? "--" : value.rssi + " dBm")
                    + "），请先靠近车辆";
        }
        return "车旁信号 " + value.rssi + " dBm，需在确认页再次点击解锁";
    }

    static String actionLabel(Command command) {
        if (command == Command.UNLOCK) return "解锁车辆（需确认）";
        if (command == Command.LOCK) return "上锁车辆";
        return "刷新车辆状态";
    }
}
