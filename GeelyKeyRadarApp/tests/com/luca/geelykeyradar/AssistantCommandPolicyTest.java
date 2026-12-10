package com.luca.geelykeyradar;

/** 语音车控策略：状态只读、上锁受安全门控、解锁永不静默。 */
public final class AssistantCommandPolicyTest {
    public static void main(String[] args) {
        parsesAssistantWords();
        statusIsAlwaysReadOnly();
        lockHonorsSafetyGates();
        unlockAlwaysNeedsConfirmationAndNearbyVehicle();
        System.out.println("AssistantCommandPolicyTest passed");
    }

    private static void parsesAssistantWords() {
        check(AssistantCommandPolicy.parse("unlock") == AssistantCommandPolicy.Command.UNLOCK, "unlock");
        check(AssistantCommandPolicy.parse("解锁车辆") == AssistantCommandPolicy.Command.UNLOCK, "中文解锁");
        check(AssistantCommandPolicy.parse("LOCK") == AssistantCommandPolicy.Command.LOCK, "lock");
        check(AssistantCommandPolicy.parse("上锁") == AssistantCommandPolicy.Command.LOCK, "中文上锁");
        check(AssistantCommandPolicy.parse("status") == AssistantCommandPolicy.Command.STATUS, "status");
        check(AssistantCommandPolicy.parse(null) == AssistantCommandPolicy.Command.STATUS, "空值默认只读");
    }

    private static void statusIsAlwaysReadOnly() {
        AssistantCommandPolicy.State off = new AssistantCommandPolicy.State();
        off.serviceRunning = false;
        off.serviceEnabled = false;
        off.bluetoothOn = false;
        off.driving = true;
        off.chargingBlocked = true;
        check(AssistantCommandPolicy.decide(AssistantCommandPolicy.Command.STATUS, off)
                == AssistantCommandPolicy.Decision.ALLOW, "状态查询不受车控门控影响");
    }

    private static void lockHonorsSafetyGates() {
        AssistantCommandPolicy.State state = ready();
        check(AssistantCommandPolicy.decide(AssistantCommandPolicy.Command.LOCK, state)
                == AssistantCommandPolicy.Decision.ALLOW, "安全状态下允许上锁");
        state.driving = true;
        check(AssistantCommandPolicy.decide(AssistantCommandPolicy.Command.LOCK, state)
                == AssistantCommandPolicy.Decision.DENY, "行驶中禁止上锁");
        state.driving = false;
        state.chargingBlocked = true;
        check(AssistantCommandPolicy.decide(AssistantCommandPolicy.Command.LOCK, state)
                == AssistantCommandPolicy.Decision.DENY, "插线禁控时禁止上锁");
        state.chargingBlocked = false;
        state.serviceEnabled = false;
        check(AssistantCommandPolicy.decide(AssistantCommandPolicy.Command.LOCK, state)
                == AssistantCommandPolicy.Decision.DENY, "总开关关闭时禁止上锁");
        state.serviceEnabled = true;
        state.bluetoothOn = false;
        check(AssistantCommandPolicy.decide(AssistantCommandPolicy.Command.LOCK, state)
                == AssistantCommandPolicy.Decision.DENY, "蓝牙关闭时禁止上锁");
    }

    private static void unlockAlwaysNeedsConfirmationAndNearbyVehicle() {
        AssistantCommandPolicy.State state = ready();
        state.nearVehicle = false;
        check(AssistantCommandPolicy.decide(AssistantCommandPolicy.Command.UNLOCK, state)
                == AssistantCommandPolicy.Decision.DENY, "不在车旁禁止解锁");
        state.nearVehicle = true;
        state.rssi = -61;
        check(AssistantCommandPolicy.decide(AssistantCommandPolicy.Command.UNLOCK, state)
                == AssistantCommandPolicy.Decision.CONFIRM, "车旁也只能进入确认页，不能直接执行");
        state.chargingBlocked = true;
        check(AssistantCommandPolicy.decide(AssistantCommandPolicy.Command.UNLOCK, state)
                == AssistantCommandPolicy.Decision.DENY, "插线禁控优先于车旁信号");
        check(AssistantCommandPolicy.reason(AssistantCommandPolicy.Command.UNLOCK, state).contains("拔线"),
                "拒绝原因必须可执行");
    }

    private static AssistantCommandPolicy.State ready() {
        AssistantCommandPolicy.State state = new AssistantCommandPolicy.State();
        state.serviceRunning = true;
        state.serviceEnabled = true;
        state.bluetoothOn = true;
        state.nearVehicle = true;
        state.rssi = -61;
        return state;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
