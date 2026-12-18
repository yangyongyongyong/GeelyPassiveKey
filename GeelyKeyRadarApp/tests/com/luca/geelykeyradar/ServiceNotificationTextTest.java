package com.luca.geelykeyradar;

/** 验证前台常驻通知文案在各状态下的严格优先级与脱敏表现。 */
public final class ServiceNotificationTextTest {

    /** 运行全部 ServiceNotificationText 单元测试。 */
    public static void main(String[] args) {
        alertOverridesEverything();
        serviceAndPermissionPriority();
        disconnectedWifiAndChargingText();
        connectedZoneText();
        System.out.println("ServiceNotificationTextTest passed");
    }

    /** 构造基础就绪输入。 */
    private static ServiceNotificationText.Input baseInput() {
        ServiceNotificationText.Input in = new ServiceNotificationText.Input();
        in.serviceEnabled = true;
        in.notificationAccess = true;
        in.listenerConnected = true;
        in.listenerDownMs = 0L;
        in.geelyConnected = false;
        in.identityLearned = true;
        in.lastZone = "不在车辆附近 (无信号)";
        in.wifiPaused = false;
        in.wifiPauseSummary = "";
        in.chargingBlocked = false;
        in.lockUnconfirmedAlertActive = false;
        in.officialAppNameForAlert = "银河";
        return in;
    }

    /** 上锁未确认告警拥有最高优先级，且按当前品牌展示对应 App 名称。 */
    private static void alertOverridesEverything() {
        ServiceNotificationText.Input in = baseInput();
        in.geelyConnected = true;
        in.lockUnconfirmedAlertActive = true;
        in.officialAppNameForAlert = "领克";
        check("⚠ 上锁未确认 · 请用领克 App 手动锁车".equals(ServiceNotificationText.build(in)),
                "告警激活时必须提示对应官方 App 手动锁车");

        in.officialAppNameForAlert = "  ";
        check("⚠ 上锁未确认 · 请用官方 App 手动锁车".equals(ServiceNotificationText.build(in)),
                "空白 App 名称应回退为官方");
    }

    /** 服务关闭 > 缺少通知权 > 监听掉绑宽限/失效。 */
    private static void serviceAndPermissionPriority() {
        ServiceNotificationText.Input in = baseInput();
        in.serviceEnabled = false;
        in.notificationAccess = false;
        check("无感进出服务已手动关闭".equals(ServiceNotificationText.build(in)), "总开关关闭最优先");

        in.serviceEnabled = true;
        check("通知使用权未开启 · 打开App授权".equals(ServiceNotificationText.build(in)), "缺通知权优先提示授权");

        in.notificationAccess = true;
        in.listenerConnected = false;
        in.listenerDownMs = 2_000L;
        check("通知桥接正在恢复 · 授权仍然保留".equals(ServiceNotificationText.build(in)),
                "宽限期内应提示正在恢复");

        in.listenerDownMs = PermissionAudit.LISTENER_REBIND_GRACE_MS;
        check("通知桥接未绑定 · 点此打开App修复".equals(ServiceNotificationText.build(in)),
                "超过宽限期应引导打开 App 修复");
    }

    /** 未连接状态下优先展示 Wi-Fi 省电（不泄露 SSID），其次插线禁控仍在扫描，其次等待或学习。 */
    private static void disconnectedWifiAndChargingText() {
        ServiceNotificationText.Input in = baseInput();
        in.wifiPaused = true;
        in.wifiPauseSummary = "Wi-Fi 驻留省电 · 低频扫描中 · 靠近自动全速";
        in.chargingBlocked = true;
        check(in.wifiPauseSummary.equals(ServiceNotificationText.build(in)),
                "Wi-Fi 暂停优先展示脱敏省电文案");

        in.wifiPauseSummary = "";
        check("低频扫描中 · 等待车辆信号".equals(ServiceNotificationText.build(in)),
                "空省电摘要应兜底默认低频文案");

        in.wifiPaused = false;
        check("插线禁控解闭锁 · 蓝牙仍在扫描".equals(ServiceNotificationText.build(in)),
                "插线禁控必须写明蓝牙仍在扫描");

        in.chargingBlocked = false;
        in.identityLearned = false;
        check("正在学习本车蓝牙身份".equals(ServiceNotificationText.build(in)),
                "未学车时应提示学习本车身份");

        in.identityLearned = true;
        in.lastZone = "车旁安全区 (-78.0 dBm)";
        check("等待银河蓝牙连接 · 车旁安全区 (-78.0 dBm)".equals(ServiceNotificationText.build(in)),
                "已学车未连接时应显示等待连接与区域");
    }

    /** 已连接时即使插着充电线也不隐藏已连接区域（告警除外）。 */
    private static void connectedZoneText() {
        ServiceNotificationText.Input in = baseInput();
        in.geelyConnected = true;
        in.lastZone = "靠近解锁区 (-65.0 dBm)";
        check("银河已连接 · 靠近解锁区 (-65.0 dBm)".equals(ServiceNotificationText.build(in)),
                "已连接时应展示当前区域");
    }

    /** 断言失败时抛出带语义说明的错误。 */
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
