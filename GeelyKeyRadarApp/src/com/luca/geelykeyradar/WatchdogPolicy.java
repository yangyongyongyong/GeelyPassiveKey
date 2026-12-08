package com.luca.geelykeyradar;

/** 后台看门狗是否启用/是否重启服务的纯逻辑，便于在没有真机时回归边界。 */
final class WatchdogPolicy {
    private WatchdogPolicy() {
    }

    /** 周期 JobScheduler 只在 ColorOS 系且用户仍开启无感服务时注册，避免其他机型无意义唤醒。 */
    static boolean shouldScheduleJob(boolean oppoFamily, boolean serviceEnabled) {
        return oppoFamily && serviceEnabled;
    }

    /** 只有用户仍开启服务且服务确实不在运行时才拉起，绝不覆盖用户主动关闭。 */
    static boolean shouldRestartService(boolean serviceEnabled, boolean serviceRunning) {
        return serviceEnabled && !serviceRunning;
    }
}
