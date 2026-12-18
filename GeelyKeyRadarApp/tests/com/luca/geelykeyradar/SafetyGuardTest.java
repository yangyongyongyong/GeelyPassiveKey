package com.luca.geelykeyradar;

/** 验证车控安全门卫的优先级、手动测试豁免范围与自动开关门控。 */
public final class SafetyGuardTest {

    /** 运行全部 SafetyGuard 单元测试。 */
    public static void main(String[] args) {
        invalidInputsAndAction();
        globalSafetyPrecedence();
        manualSkipsIdentityAndAutoToggles();
        autoEnforcesIdentityAndActionToggles();
        officialAppNameFallback();
        System.out.println("SafetyGuardTest passed");
    }

    /** 构造全部条件都放行的基准输入。 */
    private static SafetyGuard.Input baseValidInput(boolean manual, PassiveKeyLogic.Action action) {
        SafetyGuard.Input in = new SafetyGuard.Input();
        in.action = action;
        in.manual = manual;
        in.serviceRunning = true;
        in.serviceEnabled = true;
        in.chargingBlocked = false;
        in.driving = false;
        in.bluetoothPermission = true;
        in.bluetoothOn = true;
        in.officialAppInstalled = true;
        in.officialAppName = "银河";
        in.identityComplete = true;
        in.autoUnlockEnabled = true;
        in.autoLockEnabled = true;
        return in;
    }

    /** 空输入与 NONE 动作必须被拒绝。 */
    private static void invalidInputsAndAction() {
        SafetyGuard.Result r1 = SafetyGuard.evaluate(null);
        check(!r1.allowed && r1.code == SafetyGuard.Code.INVALID_ACTION, "null 输入应返回 INVALID_ACTION");

        SafetyGuard.Input in = baseValidInput(false, PassiveKeyLogic.Action.NONE);
        SafetyGuard.Result r2 = SafetyGuard.evaluate(in);
        check(!r2.allowed && r2.code == SafetyGuard.Code.INVALID_ACTION, "NONE 动作应被拦截");
    }

    /** 全局保护按 总开关 -> 插线 -> 行驶 -> 蓝牙权限 -> 蓝牙开关 -> 官方客户端 严格排序。 */
    private static void globalSafetyPrecedence() {
        SafetyGuard.Input in = baseValidInput(true, PassiveKeyLogic.Action.UNLOCK);
        in.serviceEnabled = false;
        in.chargingBlocked = true;
        in.driving = true;
        in.bluetoothPermission = false;
        in.bluetoothOn = false;
        in.officialAppInstalled = false;
        check(SafetyGuard.evaluate(in).code == SafetyGuard.Code.SERVICE_DISABLED, "总开关关闭应最先拦截");

        in.serviceEnabled = true;
        in.serviceRunning = false;
        check(SafetyGuard.evaluate(in).code == SafetyGuard.Code.SERVICE_DISABLED, "服务未运行同样拦截");

        in.serviceRunning = true;
        check(SafetyGuard.evaluate(in).code == SafetyGuard.Code.CHARGING_BLOCKED, "插线禁控应优先于行驶与蓝牙");

        in.chargingBlocked = false;
        check(SafetyGuard.evaluate(in).code == SafetyGuard.Code.DRIVING_BLOCKED, "行驶保护应优先于蓝牙检查");

        in.driving = false;
        check(SafetyGuard.evaluate(in).code == SafetyGuard.Code.BLUETOOTH_PERMISSION_MISSING, "蓝牙权限应优先于开关检查");

        in.bluetoothPermission = true;
        check(SafetyGuard.evaluate(in).code == SafetyGuard.Code.BLUETOOTH_OFF, "蓝牙关闭应优先于官方端安装检查");

        in.bluetoothOn = true;
        SafetyGuard.Result missingApp = SafetyGuard.evaluate(in);
        check(!missingApp.allowed && missingApp.code == SafetyGuard.Code.OFFICIAL_APP_MISSING, "缺少官方 App 应拦截");
        check("请先安装银河".equals(missingApp.reason), "缺少官方端文案应带上具体 App 名称");
    }

    /** 手动测试允许在未学车、或自动解锁/上锁分开关关闭时验证官方链路，但仍受插线和行驶保护。 */
    private static void manualSkipsIdentityAndAutoToggles() {
        SafetyGuard.Input in = baseValidInput(true, PassiveKeyLogic.Action.LOCK);
        in.identityComplete = false;
        in.autoUnlockEnabled = false;
        in.autoLockEnabled = false;
        SafetyGuard.Result ok = SafetyGuard.evaluate(in);
        check(ok.allowed && ok.code == SafetyGuard.Code.OK, "手动测试不应被未学车或自动开关拦截");

        in.driving = true;
        check(!SafetyGuard.evaluate(in).allowed, "手动测试依然受行驶保护约束");
    }

    /** 自动车控必须完成身份学习且开启对应动作分开关。 */
    private static void autoEnforcesIdentityAndActionToggles() {
        SafetyGuard.Input unlockIn = baseValidInput(false, PassiveKeyLogic.Action.UNLOCK);
        unlockIn.identityComplete = false;
        check(SafetyGuard.evaluate(unlockIn).code == SafetyGuard.Code.IDENTITY_INCOMPLETE, "未学车不得自动解锁");

        unlockIn.identityComplete = true;
        unlockIn.autoUnlockEnabled = false;
        unlockIn.autoLockEnabled = true;
        SafetyGuard.Result unlockDenied = SafetyGuard.evaluate(unlockIn);
        check(unlockDenied.code == SafetyGuard.Code.AUTO_ACTION_DISABLED, "自动解锁关闭时应拦截解锁");
        check(unlockDenied.reason.contains("靠近自动解锁已关闭"), "应返回对应解锁关闭文案");

        unlockIn.autoUnlockEnabled = true;
        check(SafetyGuard.evaluate(unlockIn).allowed, "自动解锁开启且其余条件满足时放行");

        SafetyGuard.Input lockIn = baseValidInput(false, PassiveKeyLogic.Action.LOCK);
        lockIn.autoLockEnabled = false;
        SafetyGuard.Result lockDenied = SafetyGuard.evaluate(lockIn);
        check(lockDenied.code == SafetyGuard.Code.AUTO_ACTION_DISABLED, "自动上锁关闭时应拦截上锁");
        check(lockDenied.reason.contains("远离自动上锁已关闭"), "应返回对应上锁关闭文案");
    }

    /** 官方客户端名称空白时应回退通用名称，避免拼接空串。 */
    private static void officialAppNameFallback() {
        SafetyGuard.Input in = baseValidInput(true, PassiveKeyLogic.Action.UNLOCK);
        in.officialAppInstalled = false;
        in.officialAppName = "   ";
        SafetyGuard.Result res = SafetyGuard.evaluate(in);
        check("请先安装官方 App".equals(res.reason), "空白 App 名称应回退为官方 App");
    }

    /** 断言失败时抛出带语义说明的错误。 */
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
