package com.luca.geelykeyradar;

/** 验证主界面纯状态文案格式化器的连续扫描、扫描开关、Wi-Fi 省电分段与动作快照大小展示。 */
public final class MainUiFormattersTest {

    /** 运行全部 MainUiFormatters 单元测试。 */
    public static void main(String[] args) {
        scanContinuityAndDuration();
        scanStateTextCases();
        wifiStatusAndNearbyLabels();
        actionSnapshotHealthFormatting();
        System.out.println("MainUiFormattersTest passed");
    }

    /** 验证连续扫描时间线、持续时长及中断原因中文映射。 */
    private static void scanContinuityAndDuration() {
        check("连续扫描：等待服务绑定".equals(
                MainUiFormatters.scanContinuityLine(false, false, 0L, 0L, "", 0L)),
                "未绑定时应提示等待服务绑定");

        String stopped = MainUiFormatters.scanContinuityLine(
                true, false, 0L, 1_700_000_000_000L, "WIFI_PAUSE", 1_700_000_010_000L);
        check(stopped.contains("当前未扫描") && stopped.contains("（Wi-Fi 驻留暂停）"),
                "未扫描时应携带最近中断原因");

        String running = MainUiFormatters.scanContinuityLine(
                true, true, 1_700_000_000_000L, 0L, "", 1_700_003_665_000L);
        check(running.contains("连续扫描开始：") && running.contains("1小时01分05秒"),
                "连续扫描超过 1 小时应展示小时/分/秒");
        check(running.contains("本次启动以来未记录"), "无中断记录时应明确标示");

        check("0分05秒".equals(MainUiFormatters.formatDuration(5_000L)), "短时长应精确到秒");
        check("（系统蓝牙关闭）".equals(MainUiFormatters.interruptReasonLabel("BLUETOOTH_OFF")),
                "已知中断码应转为中文");
        check("（CUSTOM_CODE）".equals(MainUiFormatters.interruptReasonLabel("CUSTOM_CODE")),
                "未知中断码应原样加括号展示");
    }

    /** 验证蓝牙扫描真实状态文案的五类核心分支。 */
    private static void scanStateTextCases() {
        check(MainUiFormatters.scanStateText(false, true, true, true, false).contains("未绑定"),
                "未绑定应提示无法确认");
        check(MainUiFormatters.scanStateText(true, false, true, false, false).contains("总开关关闭"),
                "总开关关闭应标明已停止");
        check(MainUiFormatters.scanStateText(true, true, false, false, false).contains("系统蓝牙已关闭"),
                "蓝牙关闭应标明无法扫描");
        check("低频扫描中（Wi-Fi 驻留）".equals(
                MainUiFormatters.scanStateText(true, true, true, true, true)),
                "Wi-Fi 驻留扫中应标明低频扫描");
        check("正在扫描".equals(
                MainUiFormatters.scanStateText(true, true, true, true, false)),
                "正常扫中应返回正在扫描");
        check("未在扫描，正在自动恢复".equals(
                MainUiFormatters.scanStateText(true, true, true, false, false)),
                "异常停扫应提示正在自动恢复");
    }

    /** 验证 Wi-Fi 省电分段摘要、总览状态行与附近采样状态标签。 */
    private static void wifiStatusAndNearbyLabels() {
        check("关闭".equals(MainUiFormatters.wifiPauseStatusLine(
                true, false, false, false, false, "NONE")),
                "双通道均关闭应显示关闭");
        check("附近已命中，确认中".equals(MainUiFormatters.wifiPauseStatusLine(
                true, false, true, false, true, "NONE")),
                "附近命中未满确认期应显示确认中");
        check("Wi-Fi 已断开 · 即将恢复全速".equals(MainUiFormatters.wifiPauseStatusLine(
                true, true, false, true, false, "CONNECTED_DISCONNECTED")),
                "断开宽限期应提示即将恢复全速");
        check("附近 Wi-Fi 已消失，即将恢复全速扫描".equals(
                MainUiFormatters.wifiPauseStatusShort(true, "NEARBY_LOST")),
                "附近消失宽限短文案应准确");
        check("已读取周边列表".equals(MainUiFormatters.nearbyStatusLabel("OK")),
                "OK 状态应转为中文");
        check("尚未采样".equals(MainUiFormatters.nearbyStatusLabel("")),
                "空状态应显示尚未采样");
    }

    /** 验证自动动作快照大小与数量格式化（KiB / MiB）。 */
    private static void actionSnapshotHealthFormatting() {
        String small = MainUiFormatters.formatActionSnapshotHealth(
                "action_snapshots=12/100 action_snapshot_bytes=51200");
        check("12 / 最多 100 个 · 50 KiB".equals(small), "小于 1MiB 应显示 KiB: " + small);

        String large = MainUiFormatters.formatActionSnapshotHealth(
                "action_snapshots=80/100 action_snapshot_bytes=2097152");
        check("80 / 最多 100 个 · 2.0 MiB".equals(large), "大于等于 1MiB 应显示 MiB: " + large);
    }

    /** 断言失败时抛出带语义说明的错误。 */
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
