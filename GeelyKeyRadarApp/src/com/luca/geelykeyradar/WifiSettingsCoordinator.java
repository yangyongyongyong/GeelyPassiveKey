package com.luca.geelykeyradar;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Handler;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 控制页 Wi-Fi 驻留省电（已连接 + 附近存在）界面与权限/名单弹窗协调器。
 *
 * 将原本内联在 MainActivity 中的两路 Wi-Fi 开关、权限申请、系统定位跳转、
 * SSID/BSSID 多选弹窗及状态行刷新从主 Activity 剥离，减小界面巨类体积。
 */
final class WifiSettingsCoordinator {

    static final int REQUEST_WIFI_SSID_PERMISSION = 1008;
    static final int REQUEST_WIFI_NEARBY_PERMISSION = 1009;

    interface Host {
        PassiveKeyService service();

        void refreshUi();

        TextView textView(String value, int sp, int color, int style);

        LinearLayout.LayoutParams supportLp();

        LinearLayout card();

        LinearLayout.LayoutParams cardLp();

        Switch switchToggle();

        void addSwitchRow(LinearLayout parent, String title, String detail, Switch toggle, boolean divider);

        Button tonalButton(String label);

        Button outlinedButton(String label);

        int dp(int value);

        int colorText();

        int colorMuted();

        int colorOutline();
    }

    private final Activity activity;
    private final Handler handler;
    private final Host host;

    private Switch wifiPauseSwitch;
    private TextView wifiPauseStatusView;
    private Button wifiPauseAddButton;
    private Button wifiPauseManageButton;
    private boolean pendingWifiSsidRead = false;

    private Switch wifiNearbySwitch;
    private TextView wifiNearbyStatusView;
    private Button wifiNearbyAddButton;
    private Button wifiNearbyManageButton;
    private boolean pendingWifiNearbyPermission = false;

    private boolean updatingSwitches = false;

    /** 构造 Wi-Fi 设置交互协调器，绑定宿主 Activity、主线程 Handler 与样式工厂。 */
    WifiSettingsCoordinator(Activity activity, Handler handler, Host host) {
        this.activity = activity;
        this.handler = handler;
        this.host = host;
    }

    /** 构建“Wi-Fi 驻留省电”卡片并挂载到控制页容器。 */
    void buildCard(LinearLayout controlsPage) {
        LinearLayout wifiCard = host.card();
        wifiPauseSwitch = host.switchToggle();
        updatingSwitches = true;
        wifiPauseSwitch.setChecked(new VehicleIdentityStore(activity).isWifiPauseEnabled());
        updatingSwitches = false;
        wifiPauseSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (updatingSwitches) return;
            VehicleIdentityStore store = new VehicleIdentityStore(activity);
            PassiveKeyService svc = host.service();
            if (svc != null) {
                svc.setWifiPauseEnabled(isChecked);
            } else {
                store.setWifiPauseEnabled(isChecked);
            }
            if (isChecked) {
                if (!WifiSsidReader.hasSsidPermission(activity)) {
                    Toast.makeText(activity,
                            "读取 Wi-Fi 名称需要定位权限，请在弹窗中允许", Toast.LENGTH_LONG).show();
                    requestWifiSsidPermission();
                } else if (!WifiSsidReader.isLocationEnabled(activity)) {
                    Toast.makeText(activity,
                            "系统定位已关闭，系统会隐藏 Wi-Fi 名称；请打开定位后再使用", Toast.LENGTH_LONG).show();
                }
                if (store.getWifiPauseSsids().isEmpty()) {
                    Toast.makeText(activity,
                            "请先添加至少一个 Wi-Fi 名称，否则不会暂停扫描", Toast.LENGTH_LONG).show();
                }
            }
            host.refreshUi();
        });
        host.addSwitchRow(wifiCard, "连接指定 Wi-Fi 时暂停扫描",
                "稳定连接名单内 Wi-Fi 且车辆安静时停止蓝牙扫描；保留每 15~30 秒短探测，离开 Wi-Fi 或见车立即恢复",
                wifiPauseSwitch, false);
        wifiPauseStatusView = host.textView("正在读取 Wi-Fi 状态…", 12, host.colorMuted(), Typeface.NORMAL);
        wifiPauseStatusView.setLineSpacing(host.dp(2), 1.08f);
        wifiCard.addView(wifiPauseStatusView, host.supportLp());
        LinearLayout wifiActionRow = new LinearLayout(activity);
        wifiActionRow.setOrientation(LinearLayout.HORIZONTAL);
        wifiPauseAddButton = host.tonalButton("记录当前 Wi-Fi");
        wifiPauseAddButton.setOnClickListener(v -> addCurrentWifiToPauseList());
        wifiPauseManageButton = host.outlinedButton("管理名单（多选）");
        wifiPauseManageButton.setOnClickListener(v -> showWifiPauseListDialog());
        LinearLayout.LayoutParams wifiAddLp = new LinearLayout.LayoutParams(0, host.dp(46), 1f);
        LinearLayout.LayoutParams wifiManageLp = new LinearLayout.LayoutParams(0, host.dp(46), 1f);
        wifiManageLp.leftMargin = host.dp(8);
        wifiActionRow.addView(wifiPauseAddButton, wifiAddLp);
        wifiActionRow.addView(wifiPauseManageButton, wifiManageLp);
        LinearLayout.LayoutParams wifiRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        wifiRowLp.topMargin = host.dp(10);
        wifiCard.addView(wifiActionRow, wifiRowLp);
        wifiCard.addView(host.textView("读取 Wi-Fi 名称需要精确定位权限并开启系统定位；本应用只比较名称，"
                        + "不保存或上传位置与周边网络列表。名单可添加多个 Wi-Fi。",
                12, host.colorMuted(), Typeface.NORMAL), host.supportLp());

        // ===== 通道 2：附近存在指定 Wi-Fi（不必连接）=====
        View nearbyDivider = new View(activity);
        nearbyDivider.setBackgroundColor(host.colorOutline());
        LinearLayout.LayoutParams nearbyDividerLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, host.dp(1));
        nearbyDividerLp.topMargin = host.dp(14);
        nearbyDividerLp.bottomMargin = host.dp(12);
        wifiCard.addView(nearbyDivider, nearbyDividerLp);
        wifiNearbySwitch = host.switchToggle();
        updatingSwitches = true;
        wifiNearbySwitch.setChecked(new VehicleIdentityStore(activity).isWifiNearbyPauseEnabled());
        updatingSwitches = false;
        wifiNearbySwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (updatingSwitches) return;
            VehicleIdentityStore store = new VehicleIdentityStore(activity);
            PassiveKeyService svc = host.service();
            if (svc != null) {
                svc.setWifiNearbyEnabled(isChecked);
            } else {
                store.setWifiNearbyPauseEnabled(isChecked);
            }
            if (isChecked) {
                if (!ensureWifiNearbyReady()) {
                    // 权限缺失时 ensure 已发起申请；避免开关看起来已开启却不生效。
                    if (wifiNearbySwitch != null && !WifiNearbyScanner.hasScanPermission(activity)) {
                        updatingSwitches = true;
                        wifiNearbySwitch.setChecked(false);
                        updatingSwitches = false;
                        if (svc != null) {
                            svc.setWifiNearbyEnabled(false);
                        } else {
                            store.setWifiNearbyPauseEnabled(false);
                        }
                    }
                } else if (store.getWifiNearbySsids().isEmpty()) {
                    Toast.makeText(activity,
                            "请先添加至少一个 Wi-Fi 名称，否则不会因周边网络暂停扫描",
                            Toast.LENGTH_LONG).show();
                }
            }
            host.refreshUi();
        });
        host.addSwitchRow(wifiCard, "附近有指定 Wi-Fi 时暂停扫描",
                "不必连接：周边出现名单内 Wi-Fi 时认为不在车辆旁，暂停连续扫描（保留低频短探测）",
                wifiNearbySwitch, false);
        wifiNearbyStatusView = host.textView("正在读取周边 Wi-Fi…", 12, host.colorMuted(), Typeface.NORMAL);
        wifiNearbyStatusView.setLineSpacing(host.dp(2), 1.08f);
        wifiCard.addView(wifiNearbyStatusView, host.supportLp());
        LinearLayout nearbyActionRow = new LinearLayout(activity);
        nearbyActionRow.setOrientation(LinearLayout.HORIZONTAL);
        wifiNearbyAddButton = host.tonalButton("记录当前 Wi-Fi（附近）");
        wifiNearbyAddButton.setOnClickListener(v -> addCurrentNearbyWifi());
        wifiNearbyManageButton = host.outlinedButton("管理附近名单");
        wifiNearbyManageButton.setOnClickListener(v -> showWifiNearbyListDialog());
        LinearLayout.LayoutParams nearbyAddLp = new LinearLayout.LayoutParams(0, host.dp(46), 1f);
        LinearLayout.LayoutParams nearbyManageLp = new LinearLayout.LayoutParams(0, host.dp(46), 1f);
        nearbyManageLp.leftMargin = host.dp(8);
        nearbyActionRow.addView(wifiNearbyAddButton, nearbyAddLp);
        nearbyActionRow.addView(wifiNearbyManageButton, nearbyManageLp);
        LinearLayout.LayoutParams nearbyRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nearbyRowLp.topMargin = host.dp(10);
        wifiCard.addView(nearbyActionRow, nearbyRowLp);
        wifiCard.addView(host.textView("该判定是尽力而为：受系统扫描缓存、定位权限与同名 AP 影响。需要精确定位时"
                        + "可记录当前 BSSID，排除隔壁同名网络。本应用不保存或上传周边网络列表。",
                12, host.colorMuted(), Typeface.NORMAL), host.supportLp());
        controlsPage.addView(wifiCard, host.cardLp());
    }

    /** 处理与 Wi-Fi 省电相关的权限授权结果；若命中则返回 true。 */
    boolean handlePermissionResult(int requestCode) {
        if (requestCode == REQUEST_WIFI_SSID_PERMISSION) {
            boolean granted = WifiSsidReader.hasSsidPermission(activity);
            boolean retry = granted && pendingWifiSsidRead;
            pendingWifiSsidRead = false;
            Toast.makeText(activity, granted
                    ? "定位权限已授予，可以读取 Wi-Fi 名称（仍需开启系统定位）"
                    : "未授予定位权限，Wi-Fi 驻留省电不会生效", Toast.LENGTH_LONG).show();
            PassiveKeyService svc = host.service();
            if (granted && svc != null) {
                svc.setWifiPauseEnabled(new VehicleIdentityStore(activity).isWifiPauseEnabled());
            }
            host.refreshUi();
            if (retry) {
                // 授权弹窗关闭后再读，避免部分 ROM 在回调瞬间尚未更新权限状态。
                handler.postDelayed(this::addCurrentWifiToPauseList, 350L);
            }
            return true;
        }
        if (requestCode == REQUEST_WIFI_NEARBY_PERMISSION) {
            boolean granted = WifiNearbyScanner.hasScanPermission(activity);
            boolean retry = granted && pendingWifiNearbyPermission;
            pendingWifiNearbyPermission = false;
            Toast.makeText(activity, granted
                    ? "已授权，可检测周边 Wi-Fi（不必连接）"
                    : "未授权，附近 Wi-Fi 判定不会生效", Toast.LENGTH_LONG).show();
            PassiveKeyService svc = host.service();
            if (granted && svc != null) {
                svc.setWifiNearbyEnabled(new VehicleIdentityStore(activity).isWifiNearbyPauseEnabled());
            }
            host.refreshUi();
            if (retry) {
                handler.postDelayed(this::addCurrentNearbyWifi, 350L);
            }
            return true;
        }
        return false;
    }

    /** 同步两路 Wi-Fi 省电开关与详细状态行。 */
    void refresh(PassiveKeyService.Status status) {
        if (status != null) {
            updatingSwitches = true;
            if (wifiPauseSwitch != null) {
                wifiPauseSwitch.setChecked(status.wifiPauseEnabled);
                wifiPauseSwitch.setEnabled(status.serviceEnabled);
            }
            if (wifiNearbySwitch != null) {
                wifiNearbySwitch.setChecked(status.wifiNearbyEnabled);
                wifiNearbySwitch.setEnabled(status.serviceEnabled);
            }
            updatingSwitches = false;
        }
        refreshWifiPauseUi(status);
        refreshWifiNearbyUi(status);
    }

    /**
     * Wi-Fi 名称属于定位敏感信息：先确认权限与系统定位已开启，再读取。
     *
     * 缺少 ACCESS_WIFI_STATE 是 Manifest 问题，只能提示安装修复版本；定位权限申请后
     * 自动重试读取，避免用户必须自己再点一次按钮。
     */
    private boolean ensureWifiSsidReady() {
        if (!WifiSsidReader.hasWifiStatePermission(activity)) {
            Toast.makeText(activity,
                    "缺少 Wi-Fi 状态权限（ACCESS_WIFI_STATE），该版本无法读取名称；请更新到修复版本",
                    Toast.LENGTH_LONG).show();
            return false;
        }
        if (!WifiSsidReader.hasSsidPermission(activity)) {
            pendingWifiSsidRead = true;
            Toast.makeText(activity, "请授予定位权限，才能读取当前 Wi-Fi 名称", Toast.LENGTH_LONG).show();
            requestWifiSsidPermission();
            return false;
        }
        if (!WifiSsidReader.isLocationEnabled(activity)) {
            Toast.makeText(activity, "系统定位已关闭，系统会隐藏 Wi-Fi 名称；请先打开定位再重试",
                    Toast.LENGTH_LONG).show();
            return false;
        }
        return true;
    }

    /** 按读取结果给出可执行的原因，而不是一律提示“读不到”。 */
    private void handleWifiSsidFailure(WifiSsidReader.Result result) {
        if (result == null) {
            Toast.makeText(activity, WifiSsidStatus.ERROR.message(), Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(activity, result.status.message(), Toast.LENGTH_LONG).show();
        if (result.status.needsLocationPermission()) {
            pendingWifiSsidRead = true;
            requestWifiSsidPermission();
        } else if (result.status.needsLocationEnabled()) {
            openLocationSettingsQuietly();
        }
    }

    /** 申请精确定位权限以读取当前连接 Wi-Fi 的 SSID。 */
    private void requestWifiSsidPermission() {
        if (WifiSsidReader.hasSsidPermission(activity)) return;
        activity.requestPermissions(new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
        }, REQUEST_WIFI_SSID_PERMISSION);
    }

    /** 把当前已连接的 Wi-Fi 加入名单（已存在则不重复添加）。 */
    private void addCurrentWifiToPauseList() {
        if (!ensureWifiSsidReady()) return;
        WifiSsidReader.Result result = WifiSsidReader.read(activity);
        if (!result.ok()) {
            handleWifiSsidFailure(result);
            return;
        }
        String current = result.ssid;
        VehicleIdentityStore store = new VehicleIdentityStore(activity);
        List<String> list = store.getWifiPauseSsids();
        if (list.contains(current)) {
            Toast.makeText(activity, "名单中已有：" + current, Toast.LENGTH_SHORT).show();
            return;
        }
        list.add(current);
        store.setWifiPauseSsids(list);
        PassiveKeyService svc = host.service();
        if (svc != null) svc.setWifiPauseSsids(list);
        Toast.makeText(activity, "已加入 Wi-Fi 名单：" + current, Toast.LENGTH_SHORT).show();
        host.refreshUi();
    }

    /** 多选管理 Wi-Fi 名单：勾选保留，取消勾选即移除；也可手动输入或记录当前网络。 */
    private void showWifiPauseListDialog() {
        VehicleIdentityStore store = new VehicleIdentityStore(activity);
        List<String> configured = store.getWifiPauseSsids();
        String current = WifiSsidReader.hasWifiStatePermission(activity)
                && WifiSsidReader.hasSsidPermission(activity)
                ? WifiSsidReader.readCurrent(activity) : "";

        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(host.dp(20), host.dp(6), host.dp(20), host.dp(2));
        content.addView(host.textView("勾选需要暂停蓝牙扫描的 Wi-Fi，可多选；取消勾选保存后即从名单移除。",
                12, host.colorMuted(), Typeface.NORMAL));

        LinearLayout listContainer = new LinearLayout(activity);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(listContainer);
        Map<String, CheckBox> boxes = new LinkedHashMap<>();
        for (String ssid : configured) addWifiCheckBox(listContainer, boxes, ssid, true);
        if (!current.isEmpty() && !boxes.containsKey(current)) {
            // 当前网络只作为可选项展示，不默认勾选，避免仅查看名单时被静默加入。
            addWifiCheckBox(listContainer, boxes, current, false);
        }
        if (boxes.isEmpty()) {
            listContainer.addView(host.textView("当前名单为空。可连接目标 Wi-Fi 后点“记录当前”，或在下方手动输入。",
                    12, host.colorMuted(), Typeface.NORMAL));
        }

        EditText input = new EditText(activity);
        input.setHint("手动输入 Wi-Fi 名称（区分大小写）");
        input.setSingleLine(true);
        input.setTextColor(host.colorText());
        input.setHintTextColor(host.colorMuted());
        Button addButton = host.outlinedButton("添加");
        LinearLayout addRow = new LinearLayout(activity);
        addRow.setOrientation(LinearLayout.HORIZONTAL);
        addRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams addInputLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams addBtnLp = new LinearLayout.LayoutParams(host.dp(88), host.dp(46));
        addBtnLp.leftMargin = host.dp(8);
        addRow.addView(input, addInputLp);
        addRow.addView(addButton, addBtnLp);
        LinearLayout.LayoutParams addRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        addRowLp.topMargin = host.dp(10);
        content.addView(addRow, addRowLp);

        Button captureButton = host.tonalButton("记录当前已连接 Wi-Fi");
        captureButton.setOnClickListener(v -> {
            if (!ensureWifiSsidReady()) return;
            WifiSsidReader.Result result = WifiSsidReader.read(activity);
            if (!result.ok()) {
                handleWifiSsidFailure(result);
                return;
            }
            String connected = result.ssid;
            if (boxes.containsKey(connected)) {
                boxes.get(connected).setChecked(true);
                Toast.makeText(activity, "名单中已有：" + connected, Toast.LENGTH_SHORT).show();
                return;
            }
            addWifiCheckBox(listContainer, boxes, connected, true);
        });
        LinearLayout.LayoutParams captureLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, host.dp(46));
        captureLp.topMargin = host.dp(10);
        content.addView(captureButton, captureLp);

        addButton.setOnClickListener(v -> {
            String normalized = WifiPausePolicy.normalizeSsid(
                    input.getText() == null ? "" : input.getText().toString());
            if (normalized.isEmpty()) {
                Toast.makeText(activity, "请输入有效的 Wi-Fi 名称", Toast.LENGTH_SHORT).show();
                return;
            }
            if (boxes.containsKey(normalized)) {
                boxes.get(normalized).setChecked(true);
                input.setText("");
                return;
            }
            addWifiCheckBox(listContainer, boxes, normalized, true);
            input.setText("");
        });

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(content);

        new AlertDialog.Builder(activity)
                .setTitle("Wi-Fi 省电名单（可多选）")
                .setView(scroll)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存名单", (dialog, which) -> {
                    List<String> selected = new ArrayList<>();
                    for (Map.Entry<String, CheckBox> entry : boxes.entrySet()) {
                        if (entry.getValue().isChecked()) selected.add(entry.getKey());
                    }
                    VehicleIdentityStore latest = new VehicleIdentityStore(activity);
                    latest.setWifiPauseSsids(selected);
                    PassiveKeyService svc = host.service();
                    if (svc != null) svc.setWifiPauseSsids(selected);
                    Toast.makeText(activity, selected.isEmpty()
                            ? "名单已清空，不会因 Wi-Fi 暂停扫描"
                            : "已保存 " + selected.size() + " 个 Wi-Fi", Toast.LENGTH_SHORT).show();
                    host.refreshUi();
                })
                .show();
    }

    /** 向名单容器追加一条可勾选的 SSID 复选框。 */
    private void addWifiCheckBox(LinearLayout container, Map<String, CheckBox> boxes,
                                 String ssid, boolean checked) {
        CheckBox box = new CheckBox(activity);
        box.setText(ssid);
        box.setTextColor(host.colorText());
        box.setTextSize(14);
        box.setChecked(checked);
        box.setPadding(host.dp(4), host.dp(6), host.dp(4), host.dp(6));
        boxes.put(ssid, box);
        container.addView(box);
    }

    /** 刷新已连接 Wi-Fi 通道的状态文本与按钮可用性。 */
    private void refreshWifiPauseUi(PassiveKeyService.Status status) {
        if (wifiPauseSwitch == null || wifiPauseStatusView == null) return;
        VehicleIdentityStore store = new VehicleIdentityStore(activity);
        boolean enabled = status != null ? status.wifiPauseEnabled : store.isWifiPauseEnabled();
        int count = status != null ? status.wifiPauseSsidCount : store.getWifiPauseSsids().size();
        String current = status != null ? status.currentWifiSsid : "";
        boolean paused = status != null && status.wifiPaused;
        boolean hasPermission = WifiSsidReader.hasSsidPermission(activity);
        boolean hasWifiState = WifiSsidReader.hasWifiStatePermission(activity);

        String currentDisplay = current;
        if (currentDisplay.isEmpty()) {
            if (!hasWifiState) {
                currentDisplay = "缺少 Wi-Fi 状态权限（需更新修复版）";
            } else if (!enabled) {
                currentDisplay = "未启用（开启后读取）";
            } else if (!hasPermission) {
                currentDisplay = "未授权定位，读不到名称";
            } else if (!WifiSsidReader.isLocationEnabled(activity)) {
                currentDisplay = "系统定位关闭，读不到名称";
            } else {
                currentDisplay = "未连接 Wi-Fi 或系统未提供名称";
            }
        }
        StringBuilder detail = new StringBuilder();
        detail.append("当前 Wi-Fi：").append(currentDisplay);
        detail.append("\n名单：").append(count).append(" 个");
        if (!enabled) {
            detail.append(" · 功能已关闭，保持正常扫描");
        } else if (paused) {
            detail.append(" · ").append(MainUiFormatters.wifiPauseStatusShort(
                    true, status.wifiPauseStatus));
        } else {
            detail.append(" · 监听中；命中名单且车辆安静后暂停");
        }
        detail.append("\n蓝牙扫描：").append(status == null
                ? MainUiFormatters.scanStateText(false, false, false, false, false)
                : MainUiFormatters.scanStateText(true, status.serviceEnabled,
                        status.bluetoothOn, status.scanning, status.wifiPaused));
        if (!hasWifiState) {
            detail.append("\n当前版本未声明 ACCESS_WIFI_STATE，系统不允许读取 Wi-Fi 状态；请更新到修复版。");
        } else if (!hasPermission) {
            detail.append("\n需要定位权限；点“记录当前 Wi-Fi”会先申请。系统定位关闭时同样读不到名称。");
        } else if (!WifiSsidReader.isLocationEnabled(activity)) {
            detail.append("\n系统定位已关闭，请打开后再记录 Wi-Fi。");
        }
        wifiPauseStatusView.setText(detail.toString());
        wifiPauseAddButton.setEnabled(hasWifiState);
        wifiPauseManageButton.setEnabled(hasWifiState);
    }

    /** 检查附近 Wi-Fi 扫描权限与低版本系统定位开关。 */
    private boolean ensureWifiNearbyReady() {
        if (!WifiNearbyScanner.hasScanPermission(activity)) {
            pendingWifiNearbyPermission = true;
            Toast.makeText(activity, "请授予“附近的 Wi-Fi 设备”权限，才能检测周边指定 Wi-Fi",
                    Toast.LENGTH_LONG).show();
            String[] missing = WifiNearbyScanner.missingPermissions(activity);
            if (missing.length > 0) {
                activity.requestPermissions(missing, REQUEST_WIFI_NEARBY_PERMISSION);
            }
            return false;
        }
        if (WifiNearbyScanner.needsLocationEnabled(activity)
                && !WifiSsidReader.isLocationEnabled(activity)) {
            Toast.makeText(activity, "系统定位已关闭，系统不会提供周边 Wi-Fi 列表；请先打开定位",
                    Toast.LENGTH_LONG).show();
            openLocationSettingsQuietly();
            return false;
        }
        return true;
    }

    /** 静默打开系统定位设置页面，部分 ROM 不支持时只保留提示。 */
    private void openLocationSettingsQuietly() {
        try {
            activity.startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
        } catch (Throwable ignored) {
        }
    }

    /** 把当前已连接网络加入「附近」名单；同时录入其 BSSID 降低同名 AP 误判。 */
    private void addCurrentNearbyWifi() {
        if (!ensureWifiNearbyReady()) return;
        WifiSsidReader.Result result = WifiSsidReader.read(activity);
        if (!result.ok()) {
            handleWifiSsidFailure(result);
            return;
        }
        String current = result.ssid;
        VehicleIdentityStore store = new VehicleIdentityStore(activity);
        List<String> list = store.getWifiNearbySsids();
        boolean added = !list.contains(current);
        PassiveKeyService svc = host.service();
        if (added) {
            list.add(current);
            store.setWifiNearbySsids(list);
            if (svc != null) svc.setWifiNearbySsids(list);
        }
        WifiNearbyScanner.Result scanned = WifiNearbyScanner.read(activity);
        List<String> bssids = store.getWifiNearbyBssids();
        int addedBssid = 0;
        if (scanned.ok()) {
            for (WifiNearbyPresence.Observation observation : scanned.observations) {
                if (!current.equals(observation.ssid)) continue;
                if (observation.bssid.isEmpty() || bssids.contains(observation.bssid)) continue;
                bssids.add(observation.bssid);
                addedBssid++;
            }
            if (addedBssid > 0) {
                store.setWifiNearbyBssids(bssids);
                if (svc != null) svc.setWifiNearbyBssids(bssids);
            }
        }
        Toast.makeText(activity, added
                ? ("已加入附近名单：" + current + (addedBssid > 0
                ? "（含 " + addedBssid + " 个 BSSID）" : ""))
                : ("附近名单中已有：" + current), Toast.LENGTH_SHORT).show();
        host.refreshUi();
    }

    /** 管理「附近存在」名单：多选 SSID，并可选择是否限定 BSSID。 */
    private void showWifiNearbyListDialog() {
        VehicleIdentityStore store = new VehicleIdentityStore(activity);
        List<String> configured = store.getWifiNearbySsids();
        List<String> configuredBssids = store.getWifiNearbyBssids();
        WifiNearbyScanner.Result scanned = WifiNearbyScanner.hasScanPermission(activity)
                ? WifiNearbyScanner.read(activity) : null;
        List<WifiNearbyPresence.Observation> observations = scanned != null
                ? scanned.observations
                : Collections.<WifiNearbyPresence.Observation>emptyList();

        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(host.dp(20), host.dp(6), host.dp(20), host.dp(2));
        content.addView(host.textView("勾选后，周边出现这些 Wi-Fi 时即暂停蓝牙扫描，无需连接。"
                        + "取消勾选保存后从名单移除。",
                12, host.colorMuted(), Typeface.NORMAL));

        LinearLayout listContainer = new LinearLayout(activity);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(listContainer);
        Map<String, CheckBox> boxes = new LinkedHashMap<>();
        for (String ssid : configured) addWifiCheckBox(listContainer, boxes, ssid, true);
        for (WifiNearbyPresence.Observation observation : observations) {
            if (observation.ssid.isEmpty() || boxes.containsKey(observation.ssid)) continue;
            addWifiCheckBox(listContainer, boxes, observation.ssid, false);
        }
        if (boxes.isEmpty()) {
            listContainer.addView(host.textView("当前名单为空，周边也暂未扫描到 Wi-Fi。可在下方手动输入公司 Wi-Fi 名称。",
                    12, host.colorMuted(), Typeface.NORMAL));
        }

        CheckBox strictBssid = new CheckBox(activity);
        strictBssid.setText("只认已记录的 BSSID（更严格，避免隔壁同名网络）");
        strictBssid.setTextColor(host.colorText());
        strictBssid.setTextSize(13);
        strictBssid.setChecked(!configuredBssids.isEmpty());
        LinearLayout.LayoutParams strictLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        strictLp.topMargin = host.dp(12);
        content.addView(strictBssid, strictLp);
        content.addView(host.textView("已记录 BSSID：" + configuredBssids.size() + " 个"
                        + (configuredBssids.isEmpty() ? "" : "\n" + String.join("\n", configuredBssids)),
                11, host.colorMuted(), Typeface.NORMAL));

        EditText input = new EditText(activity);
        input.setHint("手动输入 Wi-Fi 名称（区分大小写）");
        input.setSingleLine(true);
        input.setTextColor(host.colorText());
        input.setHintTextColor(host.colorMuted());
        Button addButton = host.outlinedButton("添加");
        LinearLayout addRow = new LinearLayout(activity);
        addRow.setOrientation(LinearLayout.HORIZONTAL);
        addRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams addInputLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams addBtnLp = new LinearLayout.LayoutParams(host.dp(88), host.dp(46));
        addBtnLp.leftMargin = host.dp(8);
        addRow.addView(input, addInputLp);
        addRow.addView(addButton, addBtnLp);
        LinearLayout.LayoutParams addRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        addRowLp.topMargin = host.dp(10);
        content.addView(addRow, addRowLp);

        final AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("附近的 Wi-Fi 名单")
                .setView(content)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        addButton.setOnClickListener(v -> {
            String value = WifiPausePolicy.normalizeSsid(input.getText().toString());
            if (value.isEmpty()) {
                Toast.makeText(activity, "请输入有效的 Wi-Fi 名称", Toast.LENGTH_SHORT).show();
                return;
            }
            if (boxes.containsKey(value)) {
                boxes.get(value).setChecked(true);
                Toast.makeText(activity, "名单中已有：" + value, Toast.LENGTH_SHORT).show();
                return;
            }
            addWifiCheckBox(listContainer, boxes, value, true);
            input.setText("");
        });
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    List<String> selected = new ArrayList<>();
                    for (Map.Entry<String, CheckBox> entry : boxes.entrySet()) {
                        if (entry.getValue().isChecked()) selected.add(entry.getKey());
                    }
                    store.setWifiNearbySsids(selected);
                    PassiveKeyService svc = host.service();
                    if (!strictBssid.isChecked()) {
                        store.setWifiNearbyBssids(new ArrayList<>());
                        if (svc != null) svc.setWifiNearbyBssids(new ArrayList<>());
                    }
                    if (svc != null) svc.setWifiNearbySsids(selected);
                    Toast.makeText(activity, "已保存附近名单：" + selected.size() + " 个网络",
                            Toast.LENGTH_SHORT).show();
                    dialog.dismiss();
                    host.refreshUi();
                }));
        dialog.show();
    }

    /** 刷新「附近存在」通道的状态行，并把真实扫描状态一并写出来。 */
    private void refreshWifiNearbyUi(PassiveKeyService.Status status) {
        if (wifiNearbySwitch == null || wifiNearbyStatusView == null) return;
        VehicleIdentityStore store = new VehicleIdentityStore(activity);
        boolean enabled = status != null ? status.wifiNearbyEnabled : store.isWifiNearbyPauseEnabled();
        int ssidCount = status != null ? status.wifiNearbySsidCount : store.getWifiNearbySsids().size();
        int bssidCount = status != null ? status.wifiNearbyBssidCount : store.getWifiNearbyBssids().size();
        boolean hit = status != null && status.wifiNearbyHit;
        int rssi = status != null ? status.wifiNearbyRssi : -127;
        boolean byNearby = status != null && status.wifiPausedByNearby;
        boolean hasPermission = WifiNearbyScanner.hasScanPermission(activity);
        boolean locationRequired = WifiNearbyScanner.needsLocationEnabled(activity);
        boolean locationOn = WifiSsidReader.isLocationEnabled(activity);

        StringBuilder detail = new StringBuilder();
        detail.append("名单：").append(ssidCount).append(" 个")
                .append(bssidCount > 0 ? "（BSSID " + bssidCount + " 个）" : "（仅按名称）");
        if (!enabled) {
            detail.append(" · 已关闭");
        } else if (byNearby) {
            detail.append(" · 已因附近网络暂停连续扫描");
        } else if (hit) {
            detail.append(" · 周边已发现名单内网络，正在累计确认");
        } else {
            detail.append(" · 监听中");
        }
        if (enabled && hit && rssi > -127) detail.append("\n命中信号：").append(rssi).append(" dBm");
        String nearbyStatusName = status != null ? status.wifiNearbyStatus : "";
        if (!nearbyStatusName.isEmpty()) {
            detail.append("\n周边采样：").append(MainUiFormatters.nearbyStatusLabel(nearbyStatusName));
        }
        detail.append("\n蓝牙扫描：").append(status == null
                ? MainUiFormatters.scanStateText(false, false, false, false, false)
                : MainUiFormatters.scanStateText(true, status.serviceEnabled,
                        status.bluetoothOn, status.scanning, status.wifiPaused));
        if (!hasPermission) {
            detail.append("\n需要“附近的 Wi-Fi 设备”权限；点按钮会先申请。");
        } else if (locationRequired && !locationOn) {
            detail.append("\n系统定位已关闭，低版本 Android 不会返回周边 Wi-Fi 列表。");
        }
        detail.append("\n该判定为尽力而为，同名 AP 与系统缓存都可能影响结果。");
        wifiNearbyStatusView.setText(detail.toString());
        wifiNearbyAddButton.setEnabled(hasPermission || status == null);
        wifiNearbyManageButton.setEnabled(hasPermission);
    }
}
