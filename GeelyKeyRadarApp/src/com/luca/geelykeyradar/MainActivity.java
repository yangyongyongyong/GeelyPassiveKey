package com.luca.geelykeyradar;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.Window;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.io.File;
import java.io.FileInputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 极简配置页。
 *
 * 只显示运行状态、本车识别、自动开关、手动链路测试、必需权限和最近日志。
 */
public class MainActivity extends Activity {

    private static final int REQUEST_BT_PERMISSIONS = 1001;
    private static final int REQUEST_LOG_EXPORT = 1002;
    private static final int REQUEST_ACTION_SNAPSHOT_EXPORT = 1004;
    private static final int REQUEST_NOTIFICATION_PERMISSION = 1003;
    private static final int REQUEST_WIDGET_BIND = 1005;
    private static final int REQUEST_WIDGET_CONFIGURE = 1006;
    private static final int REQUEST_RANGING_PERMISSION = 1007;
    private static final int REQUEST_WIFI_SSID_PERMISSION = 1008;
    private static final int REQUEST_WIFI_NEARBY_PERMISSION = 1009;
    private static final ExecutorService LOG_EXPORT_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final ExecutorService LOG_UPLOAD_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean LOG_EXPORT_BUSY = new AtomicBoolean();
    private static final AtomicBoolean LOG_UPLOAD_BUSY = new AtomicBoolean();
    private static final int TAB_OVERVIEW = 0;
    private static final int TAB_CONTROLS = 1;
    private static final int TAB_MAINTENANCE = 2;
    private static final int COLOR_BG = Color.rgb(8, 13, 18);
    private static final int COLOR_CARD = Color.rgb(17, 24, 32);
    private static final int COLOR_SURFACE_VARIANT = Color.rgb(24, 34, 45);
    private static final int COLOR_SURFACE_HIGH = Color.rgb(30, 42, 54);
    private static final int COLOR_OUTLINE = Color.rgb(43, 60, 74);
    private static final int COLOR_TEXT = Color.rgb(232, 238, 245);
    private static final int COLOR_MUTED = Color.rgb(156, 171, 186);
    private static final int COLOR_PRIMARY = Color.rgb(102, 211, 250);
    private static final int COLOR_ON_PRIMARY = Color.rgb(5, 45, 59);
    private static final int COLOR_PRIMARY_CONTAINER = Color.rgb(16, 59, 76);
    private static final int COLOR_ON_PRIMARY_CONTAINER = Color.rgb(186, 237, 255);
    private static final int COLOR_ACCENT = COLOR_PRIMARY;
    private static final int COLOR_GREEN = Color.rgb(101, 214, 163);
    private static final int COLOR_GREEN_CONTAINER = Color.rgb(20, 59, 43);
    private static final int COLOR_RED = Color.rgb(255, 154, 168);
    private static final int COLOR_RED_CONTAINER = Color.rgb(68, 31, 38);
    private static final int COLOR_AMBER = Color.rgb(247, 198, 91);
    private static final int COLOR_AMBER_CONTAINER = Color.rgb(58, 47, 20);

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refreshRunnable = new Runnable() {
        @Override
        public void run() {
            refreshUi();
            handler.postDelayed(this, 500L);
        }
    };

    private PassiveKeyService service;
    private boolean bound = false;
    private boolean binding = false;
    private boolean settingSwitches = false;
    /** 授权成功后的自动重试标记：用户申请定位权限后不必再点一次“记录当前 Wi-Fi”。 */
    private boolean pendingWifiSsidRead = false;

    private TextView statusView;
    private TextView topStatusChip;
    private LinearLayout liveActivityCard;
    private LiveActivity.Stage lastLiveStage = LiveActivity.Stage.STARTING;
    private TextView liveActivityBadgeView;
    private TextView liveActivityTitleView;
    private TextView liveActivityDetailView;
    private TextView heroTitleView;
    private TextView heroDetailView;
    private TextView heroSignalView;
    private TextView heroSignalUnitView;
    private TextView heroZoneView;
    private TextView overviewVehicleTitleView;
    private TextView overviewVehicleDetailView;
    private TextView overviewVehicleMetaView;
    private TextView heroOfficialClientBadgeView;
    private TextView manualChannelHintView;
    private TextView latestUnlockTelemetryView;
    private TextView recentControlsView;
    private ControlHistoryStore controlHistoryStore;
    private TextView brandModeAutoBtn;
    private TextView brandModeConsumerBtn;
    private TextView brandModeGalaxyBtn;
    private TextView brandModeLynkcoBtn;
    private TextView brandModeGeometryBtn;
    private TextView garageModeSummaryView;
    private LinearLayout garageListContainer;
    private Button garageMultiAutoButton;
    private TextView officialClientsDetailView;
    private String lastGarageRenderSignature = "";
    private TextView scan3mTitleView;
    private TextView scan3mSummaryView;
    private TextView overviewHealthTitleView;
    private TextView overviewHealthDetailView;
    private LinearLayout overviewHealthCard;
    private LinearLayout overviewServiceAnomalyCard;
    private TextView overviewServiceAnomalyTitleView;
    private TextView overviewServiceAnomalyDetailView;
    private TextView broadcastPeriodStatusView;
    private Button broadcastPeriodButton;
    private TextView companionAuxStatusView;
    private Button companionAuxButton;
    private TextView unlockTraceView;
    private TextView bluetoothCapabilityView;
    private Switch try2mPhySwitch;
    private TextView rangingDistanceView;
    private TextView rangingDetailView;
    private ProgressBar rangingBar;
    private Button rangingButton;
    private final BleRangingController rangingController = new BleRangingController();
    private LinearLayout overviewOnboardingCard;
    private TextView overviewOnboardingTitleView;
    private TextView overviewOnboardingDetailView;
    private boolean checkedAutoOnboarding = false;
    private RssiChartView rssiChartView;
    private TextView rssiChartSummaryView;
    private TextView vehicleParamView;
    private TextView identityView;
    private TextView thresholdView;
    private TextView thresholdSourceView;
    private TextView thresholdDefaultsView;
    private TextView permissionView;
    private TextView updateStatusView;
    private TextView logView;
    private Switch serviceMasterSwitch;
    private Switch autoUnlockSwitch;
    private Switch autoLockSwitch;
    private Switch blockChargingSwitch;
    private Switch powerSaveSwitch;
    private Switch wifiPauseSwitch;
    private Switch wifiNearbySwitch;
    private TextView wifiNearbyStatusView;
    private Button wifiNearbyManageButton;
    private Button wifiNearbyAddButton;
    private boolean pendingWifiNearbyPermission;
    private TextView wifiPauseStatusView;
    private Button wifiPauseManageButton;
    private Button wifiPauseAddButton;
    private Switch unlockOnConnectSwitch;
    private Button manualUnlockButton;
    private Button manualLockButton;
    private TextView manualControlView;
    private Button exportLogButton;
    private Button uploadLogButton;
    private TextView uploadLogStatusView;
    private TextView deviceUidView;
    private Button exportActionSnapshotsButton;
    private TextView actionSnapshotStatusView;
    private Button permissionGuideButton;
    private Button updateActionButton;
    private Switch autoUpdateSwitch;
    private Switch betaUpdateSwitch;
    private Switch widgetFallbackSwitch;
    private TextView widgetFallbackStatusView;
    private Button widgetBindButton;
    private Button widgetConfigureButton;
    private ScrollView mainScrollView;
    private LinearLayout overviewPage;
    private LinearLayout controlsPage;
    private LinearLayout maintenancePage;
    private LinearLayout topAppBar;
    private LinearLayout bottomNavigationBar;
    private LinearLayout overviewTab;
    private LinearLayout controlsTab;
    private LinearLayout maintenanceTab;
    private FrameLayout overviewTabIconContainer;
    private FrameLayout controlsTabIconContainer;
    private FrameLayout maintenanceTabIconContainer;
    private ImageView overviewTabIcon;
    private ImageView controlsTabIcon;
    private ImageView maintenanceTabIcon;
    private TextView overviewTabLabel;
    private TextView controlsTabLabel;
    private TextView maintenanceTabLabel;
    private View maintenanceBadge;
    private int activeTab = TAB_OVERVIEW;
    private boolean settingUpdateSwitch;
    private boolean settingWidgetSwitch;
    private boolean pendingInstallAfterPermission;
    private String exportSnapshot = "service_snapshot=unavailable";
    private String actionSnapshotExportSnapshot = "service_snapshot=unavailable";
    private java.util.List<LiveActivityTrace.Entry> currentLiveTrace = java.util.Collections.emptyList();
    private Dialog thresholdSettingsDialog;
    private VehicleParameterProbe parameterProbe;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            if (binder instanceof PassiveKeyService.LocalBinder) {
                service = ((PassiveKeyService.LocalBinder) binder).getService();
            }
            bound = true;
            binding = false;
            refreshUi();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            service = null;
            bound = false;
            binding = false;
            refreshUi();
        }
    };

    /** 初始化界面及日志仓库，恢复尚未完成的导出快照。 */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DiagnosticLog.initialize(this);
        parameterProbe = new VehicleParameterProbe(this);
        controlHistoryStore = new ControlHistoryStore(this);
        if (savedInstanceState != null) {
            exportSnapshot = savedInstanceState.getString("diagnostic_snapshot", exportSnapshot);
            actionSnapshotExportSnapshot = savedInstanceState.getString("action_snapshot_export", actionSnapshotExportSnapshot);
        }
        buildUi();
        configureEdgeToEdge();
        if (savedInstanceState != null) {
            setTab(savedInstanceState.getInt("active_tab", TAB_OVERVIEW));
        }
        handler.postDelayed(() -> handleUpdateIntent(getIntent()), 350L);
        handler.postDelayed(this::maybeAutoLaunchFirstConnectGuide, 250L);
    }

    /** Android 15/16 默认 edge-to-edge；统一由窗口 insets 给顶栏和底栏留安全区。 */
    private void configureEdgeToEdge() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Api30Insets.configure(getWindow());
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarColor(Color.TRANSPARENT);
        }
        getWindow().getDecorView().requestApplyInsets();
    }

    /** API 30 类型引用隔离，避免 Android 10 在加载 MainActivity 时解析新类。 */
    private static final class Api30Insets {
        static void configure(Window window) {
            window.setDecorFitsSystemWindows(false);
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
            android.view.WindowInsetsController controller =
                    window.getDecorView().getWindowInsetsController();
            if (controller != null) {
                controller.setSystemBarsAppearance(0,
                        android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        }

        static int[] systemBars(WindowInsets insets) {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
            return new int[]{bars.top, bars.bottom};
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        startPassiveKeyService();
        bindPassiveKeyService();
        VehicleIdentityStore widgetStore = new VehicleIdentityStore(this);
        if (widgetStore.isWidgetFallbackEnabled()) {
            if (WidgetTokenBridge.isStarted()) {
                WidgetTokenBridge.refreshNow();
            } else if (widgetStore.isServiceEnabled()) {
                WidgetTokenBridge.start(this);
            }
        }
        if (KeyNotificationBridgeService.isNotificationListenerEnabled(this)
                && !KeyNotificationBridgeService.isListenerConnected()) {
            KeyNotificationBridgeService.ensureRebound(this);
            KeyNotificationBridgeService.requestImmediateRecovery(this);
        }
        parameterProbe.start();
        if (pendingInstallAfterPermission && UpdateManager.canInstallPackages(this)) {
            pendingInstallAfterPermission = false;
            handler.postDelayed(this::promptInstallUpdate, 250L);
        }
        UpdateManager.maybeAutoCheck(this);
        DailyActiveReporter.maybeReport(this);
        CompanionDeviceSupport.refresh(this);
        handleUpdateIntent(getIntent());
        handler.removeCallbacks(refreshRunnable);
        handler.post(refreshRunnable);
    }

    @Override
    protected void onPause() {
        stopRanging("页面离开");
        handler.removeCallbacks(refreshRunnable);
        if (bound || binding) {
            try {
                unbindService(connection);
            } catch (Throwable ignored) {
            }
            bound = false;
            binding = false;
            service = null;
        }
        super.onPause();
    }

    /** 页面销毁时关闭所属设置窗口，不保留旧Activity或尚未保存的输入。 */
    @Override
    protected void onDestroy() {
        stopRanging("页面销毁");
        if (thresholdSettingsDialog != null) {
            thresholdSettingsDialog.dismiss();
            thresholdSettingsDialog = null;
        }
        if (parameterProbe != null) parameterProbe.stop();
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleUpdateIntent(intent);
    }

    /** 从实际安装包读取版本名和构建号；界面显示不硬编码，读取失败不影响服务。 */
    private String installedVersionLabel() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            String versionName = info.versionName == null ? "" : info.versionName.trim();
            String displayName = versionName.isEmpty() ? "未知"
                    : (versionName.startsWith("v") ? versionName : "v" + versionName);
            return "版本：" + displayName + "（构建 " + info.getLongVersionCode() + "）";
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
            return "版本：读取失败";
        }
    }

    /**
     * Material 3 信息架构：固定顶部栏 + 三页底部导航。
     * 概览只放当前状态与快捷动作，控制页放自动动作，维护页放权限、更新和诊断。
     */
    private void buildUi() {
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setBackgroundColor(COLOR_BG);

        topAppBar = buildTopAppBar();
        screen.addView(topAppBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        mainScrollView = new ScrollView(this);
        mainScrollView.setFillViewport(true);
        mainScrollView.setClipToPadding(false);
        mainScrollView.setBackgroundColor(COLOR_BG);
        LinearLayout pageRoot = new LinearLayout(this);
        pageRoot.setOrientation(LinearLayout.VERTICAL);
        pageRoot.setPadding(dp(18), dp(2), dp(18), dp(24));

        overviewPage = page();
        controlsPage = page();
        maintenancePage = page();
        controlsPage.setVisibility(View.GONE);
        maintenancePage.setVisibility(View.GONE);
        pageRoot.addView(overviewPage);
        pageRoot.addView(controlsPage);
        pageRoot.addView(maintenancePage);

        buildOverviewContent();
        buildControlsContent();
        buildMaintenanceContent();

        mainScrollView.addView(pageRoot, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT
        ));
        screen.addView(mainScrollView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        bottomNavigationBar = buildBottomNavigation();
        screen.addView(bottomNavigationBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        setContentView(screen);
        screen.setOnApplyWindowInsetsListener((view, insets) -> {
            int top;
            int bottom;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                int[] bars = Api30Insets.systemBars(insets);
                top = bars[0];
                bottom = bars[1];
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            topAppBar.setPadding(dp(20), top + dp(8), dp(20), dp(8));
            bottomNavigationBar.setPadding(0, 0, 0, bottom);
            return insets;
        });
        screen.requestApplyInsets();
        setTab(TAB_OVERVIEW);
    }

    private LinearLayout buildTopAppBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setPadding(dp(20), dp(8), dp(20), dp(8));

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams titlesLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titles.addView(text("吉利无感钥匙", 22, COLOR_TEXT, Typeface.BOLD));
        TextView subtitle = text("吉利 · 银河 · 领克 · 几何 · 多车无感进出", 12, COLOR_MUTED, Typeface.NORMAL);
        LinearLayout.LayoutParams subtitleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        subtitleLp.topMargin = dp(2);
        titles.addView(subtitle, subtitleLp);
        titleRow.addView(titles, titlesLp);

        topStatusChip = text("启动中", 12, COLOR_ON_PRIMARY_CONTAINER, Typeface.BOLD);
        topStatusChip.setGravity(Gravity.CENTER);
        topStatusChip.setPadding(dp(12), dp(7), dp(12), dp(7));
        topStatusChip.setBackground(roundedBackground(COLOR_PRIMARY_CONTAINER, 999));
        topStatusChip.setContentDescription("应用运行状态");
        topStatusChip.setOnClickListener(v -> setTab(TAB_MAINTENANCE));
        titleRow.addView(topStatusChip);
        bar.addView(titleRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        liveActivityCard = new LinearLayout(this);
        liveActivityCard.setOrientation(LinearLayout.HORIZONTAL);
        liveActivityCard.setGravity(Gravity.CENTER_VERTICAL);
        liveActivityCard.setPadding(dp(14), dp(10), dp(12), dp(10));
        liveActivityCard.setMinimumHeight(dp(62));
        liveActivityCard.setClickable(true);
        liveActivityCard.setFocusable(true);
        liveActivityCard.setOnClickListener(v -> {
            if (lastLiveStage == LiveActivity.Stage.NOTIFICATION_ACCESS
                    || lastLiveStage == LiveActivity.Stage.LISTENER_RECONNECTING) {
                startActivity(new Intent(MainActivity.this, PermissionGuideActivity.class));
            } else {
                setTab(TAB_OVERVIEW);
            }
        });
        liveActivityCard.setContentDescription("现在正在等待车辆蓝牙信号");
        liveActivityCard.setBackground(rippleBackground(COLOR_SURFACE_VARIANT, COLOR_OUTLINE, 16,
                Color.argb(28, 255, 255, 255)));

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.addView(text("现在正在 · 实时行为", 11, COLOR_MUTED, Typeface.BOLD));
        liveActivityTitleView = text("正在连接服务", 15, COLOR_TEXT, Typeface.BOLD);
        liveActivityTitleView.setAccessibilityHeading(true);
        liveActivityTitleView.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout.LayoutParams liveTitleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        liveTitleLp.topMargin = dp(3);
        copy.addView(liveActivityTitleView, liveTitleLp);
        liveActivityDetailView = text("正在启动扫描与通知桥接", 12, COLOR_MUTED, Typeface.NORMAL);
        liveActivityDetailView.setMaxLines(2);
        liveActivityDetailView.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout.LayoutParams liveDetailLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        liveDetailLp.topMargin = dp(2);
        copy.addView(liveActivityDetailView, liveDetailLp);
        liveActivityCard.addView(copy, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        liveActivityBadgeView = text("启动", 11, COLOR_ON_PRIMARY_CONTAINER, Typeface.BOLD);
        liveActivityBadgeView.setGravity(Gravity.CENTER);
        liveActivityBadgeView.setPadding(dp(10), dp(5), dp(10), dp(5));
        liveActivityBadgeView.setBackground(roundedBackground(COLOR_PRIMARY_CONTAINER, 999));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        badgeLp.leftMargin = dp(10);
        liveActivityCard.addView(liveActivityBadgeView, badgeLp);

        LinearLayout.LayoutParams liveCardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        liveCardLp.topMargin = dp(10);
        bar.addView(liveActivityCard, liveCardLp);
        return bar;
    }

    private void buildOverviewContent() {
        overviewOnboardingCard = clickableCard();
        overviewOnboardingCard.setVisibility(View.GONE);
        LinearLayout onboardingHeader = new LinearLayout(this);
        onboardingHeader.setGravity(Gravity.CENTER_VERTICAL);
        overviewOnboardingTitleView = text("继续完成首次连接引导", 15, COLOR_PRIMARY, Typeface.BOLD);
        onboardingHeader.addView(overviewOnboardingTitleView, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        onboardingHeader.addView(text("›", 24, COLOR_PRIMARY, Typeface.NORMAL));
        overviewOnboardingCard.addView(onboardingHeader);
        overviewOnboardingDetailView = text("按向导完成选车、权限检查与首次连车学习", 12, COLOR_MUTED, Typeface.NORMAL);
        LinearLayout.LayoutParams obDetailLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        obDetailLp.topMargin = dp(6);
        overviewOnboardingCard.addView(overviewOnboardingDetailView, obDetailLp);
        overviewOnboardingCard.setOnClickListener(v ->
                startActivity(new Intent(MainActivity.this, FirstConnectGuideActivity.class)));
        overviewPage.addView(overviewOnboardingCard, cardLp());

        addSection(overviewPage, "实时状态");
        LinearLayout hero = heroCard();
        LinearLayout heroTopRow = new LinearLayout(this);
        heroTopRow.setOrientation(LinearLayout.HORIZONTAL);
        heroTopRow.setGravity(Gravity.CENTER_VERTICAL);
        heroTopRow.addView(text("当前连接", 12, COLOR_PRIMARY, Typeface.BOLD),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        heroOfficialClientBadgeView = text("双端自动", 11, COLOR_ON_PRIMARY_CONTAINER, Typeface.BOLD);
        heroOfficialClientBadgeView.setPadding(dp(9), dp(4), dp(9), dp(4));
        heroOfficialClientBadgeView.setBackground(roundedBackground(COLOR_PRIMARY_CONTAINER, 999));
        heroTopRow.addView(heroOfficialClientBadgeView);
        hero.addView(heroTopRow);
        heroTitleView = text("正在连接服务", 25, COLOR_TEXT, Typeface.BOLD);
        LinearLayout.LayoutParams heroTitleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        heroTitleLp.topMargin = dp(8);
        hero.addView(heroTitleView, heroTitleLp);

        LinearLayout signalRow = new LinearLayout(this);
        signalRow.setGravity(Gravity.BOTTOM);
        heroSignalView = text("无信号", 18, COLOR_TEXT, Typeface.BOLD);
        heroSignalView.setGravity(Gravity.BOTTOM);
        signalRow.addView(heroSignalView);
        heroSignalUnitView = text("dBm", 14, COLOR_MUTED, Typeface.NORMAL);
        heroSignalUnitView.setVisibility(View.GONE);
        LinearLayout.LayoutParams unitLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        unitLp.leftMargin = dp(6);
        unitLp.bottomMargin = dp(7);
        signalRow.addView(heroSignalUnitView, unitLp);
        heroZoneView = text("等待服务绑定", 13, COLOR_MUTED, Typeface.NORMAL);
        LinearLayout.LayoutParams signalRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        signalRowLp.topMargin = dp(10);
        hero.addView(signalRow, signalRowLp);
        LinearLayout.LayoutParams zoneLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        zoneLp.topMargin = dp(4);
        hero.addView(heroZoneView, zoneLp);

        heroDetailView = text("服务启动后会自动扫描车辆", 13, COLOR_MUTED, Typeface.NORMAL);
        LinearLayout.LayoutParams heroDetailLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        heroDetailLp.topMargin = dp(8);
        hero.addView(heroDetailView, heroDetailLp);
        addDivider(hero);
        serviceMasterSwitch = switchToggle();
        addSwitchRow(hero, "自动运行", "关闭后停止扫描与所有自动解闭锁动作",
                serviceMasterSwitch, true);
        serviceMasterSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (settingSwitches) return;
            if (service != null) {
                service.setServiceEnabled(isChecked);
            } else {
                new VehicleIdentityStore(MainActivity.this).setServiceEnabled(isChecked);
                if (isChecked) startPassiveKeyService();
            }
            refreshUi();
        });
        overviewPage.addView(hero, cardLp());

        overviewServiceAnomalyCard = clickableCard();
        overviewServiceAnomalyCard.setVisibility(View.GONE);
        LinearLayout anomalyHeader = new LinearLayout(this);
        anomalyHeader.setGravity(Gravity.CENTER_VERTICAL);
        overviewServiceAnomalyTitleView = text("后台服务异常", 16, COLOR_RED, Typeface.BOLD);
        anomalyHeader.addView(overviewServiceAnomalyTitleView, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        anomalyHeader.addView(text("›", 28, COLOR_RED, Typeface.NORMAL));
        overviewServiceAnomalyCard.addView(anomalyHeader);
        overviewServiceAnomalyDetailView = text("", 13, COLOR_TEXT, Typeface.NORMAL);
        LinearLayout.LayoutParams anomalyDetailLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        anomalyDetailLp.topMargin = dp(8);
        overviewServiceAnomalyCard.addView(overviewServiceAnomalyDetailView, anomalyDetailLp);
        overviewServiceAnomalyCard.setOnClickListener(v ->
                startActivity(new Intent(MainActivity.this, PermissionGuideActivity.class)));
        overviewPage.addView(overviewServiceAnomalyCard, cardLp());

        addSection(overviewPage, "快捷控制");
        LinearLayout manualCard = card();
        manualChannelHintView = text("打开前请先在对应官方 App（吉利 / 银河 / 领克 / 几何）连接车辆", 12, COLOR_MUTED, Typeface.NORMAL);
        manualCard.addView(manualChannelHintView);
        LinearLayout manualButtons = new LinearLayout(this);
        manualButtons.setOrientation(LinearLayout.HORIZONTAL);
        manualUnlockButton = filledButton("解锁");
        manualLockButton = tonalButton("上锁");
        manualUnlockButton.setOnClickListener(view -> requestManualControl(PassiveKeyLogic.Action.UNLOCK));
        manualLockButton.setOnClickListener(view -> requestManualControl(PassiveKeyLogic.Action.LOCK));
        LinearLayout.LayoutParams unlockButtonLp = new LinearLayout.LayoutParams(0, dp(50), 1f);
        unlockButtonLp.rightMargin = dp(5);
        LinearLayout.LayoutParams lockButtonLp = new LinearLayout.LayoutParams(0, dp(50), 1f);
        lockButtonLp.leftMargin = dp(5);
        manualButtons.addView(manualUnlockButton, unlockButtonLp);
        manualButtons.addView(manualLockButton, lockButtonLp);
        LinearLayout.LayoutParams manualButtonsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(50));
        manualButtonsLp.topMargin = dp(14);
        manualCard.addView(manualButtons, manualButtonsLp);
        manualControlView = text("等待服务绑定", 13, COLOR_MUTED, Typeface.NORMAL);
        LinearLayout.LayoutParams manualStatusLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        manualStatusLp.topMargin = dp(12);
        manualCard.addView(manualControlView, manualStatusLp);
        overviewPage.addView(manualCard, cardLp());

        addSection(overviewPage, "最新解闭锁");
        LinearLayout recentControlsCard = card();
        recentControlsCard.addView(text("本次首包与解锁记录", 16, COLOR_TEXT, Typeface.BOLD));
        latestUnlockTelemetryView = text("本次首包发现：暂无记录\n本次解锁：暂无记录", 14, COLOR_TEXT, Typeface.BOLD);
        latestUnlockTelemetryView.setLineSpacing(dp(4), 1.2f);
        LinearLayout.LayoutParams telemetryLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        telemetryLp.topMargin = dp(10);
        recentControlsCard.addView(latestUnlockTelemetryView, telemetryLp);
        addDivider(recentControlsCard);
        recentControlsCard.addView(text("最近 3 次上锁 / 解锁时间", 14, COLOR_MUTED, Typeface.BOLD));
        recentControlsView = text("暂无解闭锁记录", 14, COLOR_TEXT, Typeface.NORMAL);
        recentControlsView.setLineSpacing(dp(4), 1.18f);
        LinearLayout.LayoutParams recentControlsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        recentControlsLp.topMargin = dp(8);
        recentControlsCard.addView(recentControlsView, recentControlsLp);
        recentControlsCard.addView(text("只记录已交给官方端的指令，不代表车辆执行回执；清空诊断日志不会清空此列表。",
                11, COLOR_MUTED, Typeface.NORMAL), supportLp());
        overviewPage.addView(recentControlsCard, cardLp());

        addSection(overviewPage, "车型与多车车库");
        LinearLayout vehicleCard = card();
        LinearLayout vehicleHeader = new LinearLayout(this);
        vehicleHeader.setGravity(Gravity.CENTER_VERTICAL);
        overviewVehicleTitleView = text("尚未识别车辆", 18, COLOR_TEXT, Typeface.BOLD);
        vehicleHeader.addView(overviewVehicleTitleView, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        garageModeSummaryView = text("双品牌自动", 11, COLOR_ON_PRIMARY_CONTAINER, Typeface.BOLD);
        garageModeSummaryView.setPadding(dp(9), dp(4), dp(9), dp(4));
        garageModeSummaryView.setBackground(roundedBackground(COLOR_PRIMARY_CONTAINER, 999));
        vehicleHeader.addView(garageModeSummaryView);
        vehicleCard.addView(vehicleHeader);

        overviewVehicleDetailView = text("支持吉利、银河、领克与几何，可添加多台车自动无感切换", 13, COLOR_MUTED,
                Typeface.NORMAL);
        LinearLayout.LayoutParams vehicleDetailLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        vehicleDetailLp.topMargin = dp(8);
        vehicleCard.addView(overviewVehicleDetailView, vehicleDetailLp);
        overviewVehicleMetaView = text("", 12, COLOR_PRIMARY, Typeface.NORMAL);
        LinearLayout.LayoutParams vehicleMetaLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        vehicleMetaLp.topMargin = dp(6);
        vehicleCard.addView(overviewVehicleMetaView, vehicleMetaLp);

        LinearLayout brandSelectorRow1 = new LinearLayout(this);
        brandSelectorRow1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brandRow1Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        brandRow1Lp.topMargin = dp(12);
        brandModeAutoBtn = brandPillButton("多品牌自动", () -> selectGlobalBrandMode(OfficialBrandPolicy.Brand.AUTO));
        brandModeConsumerBtn = brandPillButton("吉利汽车", () -> selectGlobalBrandMode(OfficialBrandPolicy.Brand.CONSUMER));
        brandModeGalaxyBtn = brandPillButton("吉利银河", () -> selectGlobalBrandMode(OfficialBrandPolicy.Brand.GALAXY));
        brandModeLynkcoBtn = brandPillButton("领克", () -> selectGlobalBrandMode(OfficialBrandPolicy.Brand.LYNKCO));
        brandModeGeometryBtn = brandPillButton("吉利几何", () -> selectGlobalBrandMode(OfficialBrandPolicy.Brand.GEOMETRY));
        LinearLayout.LayoutParams pill1Lp = new LinearLayout.LayoutParams(0, dp(36), 1f);
        pill1Lp.rightMargin = dp(6);
        LinearLayout.LayoutParams pill2Lp = new LinearLayout.LayoutParams(0, dp(36), 1f);
        pill2Lp.rightMargin = dp(6);
        LinearLayout.LayoutParams pill3Lp = new LinearLayout.LayoutParams(0, dp(36), 1f);
        brandSelectorRow1.addView(brandModeAutoBtn, pill1Lp);
        brandSelectorRow1.addView(brandModeConsumerBtn, pill2Lp);
        brandSelectorRow1.addView(brandModeGalaxyBtn, pill3Lp);
        vehicleCard.addView(brandSelectorRow1, brandRow1Lp);

        LinearLayout brandSelectorRow2 = new LinearLayout(this);
        brandSelectorRow2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brandRow2Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        brandRow2Lp.topMargin = dp(6);
        LinearLayout.LayoutParams pill4Lp = new LinearLayout.LayoutParams(0, dp(36), 1f);
        pill4Lp.rightMargin = dp(6);
        LinearLayout.LayoutParams pill5Lp = new LinearLayout.LayoutParams(0, dp(36), 1f);
        brandSelectorRow2.addView(brandModeLynkcoBtn, pill4Lp);
        brandSelectorRow2.addView(brandModeGeometryBtn, pill5Lp);
        vehicleCard.addView(brandSelectorRow2, brandRow2Lp);

        garageListContainer = new LinearLayout(this);
        garageListContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams garageListLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        garageListLp.topMargin = dp(10);
        vehicleCard.addView(garageListContainer, garageListLp);

        LinearLayout garageActionRow = new LinearLayout(this);
        garageActionRow.setOrientation(LinearLayout.HORIZONTAL);
        Button addCarBtn = tonalButton("+ 添加车型 / 新车");
        addCarBtn.setOnClickListener(v -> promptAddOrEditVehicle(null));
        garageMultiAutoButton = outlinedButton("全部多车自动");
        garageMultiAutoButton.setOnClickListener(v -> switchToMultiCarAutoMode());
        garageMultiAutoButton.setVisibility(View.GONE);
        LinearLayout.LayoutParams addCarLp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        LinearLayout.LayoutParams multiLp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        multiLp.leftMargin = dp(8);
        garageActionRow.addView(addCarBtn, addCarLp);
        garageActionRow.addView(garageMultiAutoButton, multiLp);
        LinearLayout.LayoutParams actionRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        actionRowLp.topMargin = dp(12);
        vehicleCard.addView(garageActionRow, actionRowLp);
        overviewPage.addView(vehicleCard, cardLp());

        addSection(overviewPage, "系统状态");
        LinearLayout scan3mCard = card();
        scan3mTitleView = text("最近 3 分钟扫描状态", 16, COLOR_TEXT, Typeface.BOLD);
        scan3mCard.addView(scan3mTitleView);
        scan3mSummaryView = text("等待服务绑定，统计最近 3 分钟蓝牙扫描频率…", 13, COLOR_MUTED, Typeface.NORMAL);
        scan3mSummaryView.setLineSpacing(dp(3), 1.15f);
        LinearLayout.LayoutParams scan3mLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        scan3mLp.topMargin = dp(8);
        scan3mCard.addView(scan3mSummaryView, scan3mLp);
        overviewPage.addView(scan3mCard, cardLp());

        overviewHealthCard = clickableCard();
        LinearLayout healthHeader = new LinearLayout(this);
        healthHeader.setGravity(Gravity.CENTER_VERTICAL);
        overviewHealthTitleView = text("正在检查系统状态", 16, COLOR_TEXT, Typeface.BOLD);
        healthHeader.addView(overviewHealthTitleView, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        healthHeader.addView(text("›", 28, COLOR_MUTED, Typeface.NORMAL));
        overviewHealthCard.addView(healthHeader);
        overviewHealthDetailView = text("", 13, COLOR_MUTED, Typeface.NORMAL);
        LinearLayout.LayoutParams healthDetailLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        healthDetailLp.topMargin = dp(8);
        overviewHealthCard.addView(overviewHealthDetailView, healthDetailLp);
        overviewHealthCard.setOnClickListener(v ->
                startActivity(new Intent(MainActivity.this, PermissionGuideActivity.class)));
        overviewPage.addView(overviewHealthCard, cardLp());
    }

    private void buildControlsContent() {
        addSection(controlsPage, "自动动作");
        LinearLayout automationCard = card();
        autoUnlockSwitch = switchToggle();
        autoLockSwitch = switchToggle();
        blockChargingSwitch = switchToggle();
        powerSaveSwitch = switchToggle();
        unlockOnConnectSwitch = switchToggle();
        settingSwitches = true;
        powerSaveSwitch.setChecked(new VehicleIdentityStore(this).isPowerSaveEnabled());
        unlockOnConnectSwitch.setChecked(new VehicleIdentityStore(this).isUnlockOnOfficialConnectEnabled());
        settingSwitches = false;
        autoUnlockSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (settingSwitches) return;
            if (service != null) service.setAutoUnlockEnabled(isChecked);
        });
        autoLockSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (settingSwitches) return;
            if (service != null) service.setAutoLockEnabled(isChecked);
        });
        blockChargingSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (settingSwitches) return;
            if (service != null) {
                service.setBlockWhenChargingEnabled(isChecked);
            } else {
                new VehicleIdentityStore(MainActivity.this).setBlockWhenChargingEnabled(isChecked);
            }
            refreshUi();
        });
        powerSaveSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (settingSwitches) return;
            if (service != null) {
                service.setPowerSaveEnabled(isChecked);
            } else {
                new VehicleIdentityStore(MainActivity.this).setPowerSaveEnabled(isChecked);
            }
            refreshUi();
        });
        addSwitchRow(automationCard, "靠近自动解锁", "接近信号达到阈值时，只解锁一次",
                autoUnlockSwitch, false);
        addSwitchRow(automationCard, "离开自动上锁", "持续远离达到确认时间后上锁，断连不会误锁",
                autoLockSwitch, false);
        addSwitchRow(automationCard, "插线禁控", "有线充电时禁止自动与手动解闭锁",
                blockChargingSwitch, false);
        unlockOnConnectSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (settingSwitches) return;
            if (service != null) {
                service.setUnlockOnOfficialConnectEnabled(isChecked);
            } else {
                new VehicleIdentityStore(MainActivity.this).setUnlockOnOfficialConnectEnabled(isChecked);
            }
            refreshUi();
        });
        addSwitchRow(automationCard, "智能省电模式",
                "离车息屏3分钟自动降频蓝牙扫描与后台轮询，见车/亮屏秒切全速，不影响解闭锁",
                powerSaveSwitch, false);
        addSwitchRow(automationCard, "连上官方端即刻解锁",
                "默认关闭（按设定解锁强度执行）；开启后连上官方钥匙即刻解锁，首次解锁更灵敏",
                unlockOnConnectSwitch, true);
        controlsPage.addView(automationCard, cardLp());

        addSection(controlsPage, "Wi-Fi 驻留省电");
        LinearLayout wifiCard = card();
        wifiPauseSwitch = switchToggle();
        settingSwitches = true;
        wifiPauseSwitch.setChecked(new VehicleIdentityStore(this).isWifiPauseEnabled());
        settingSwitches = false;
        wifiPauseSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (settingSwitches) return;
            VehicleIdentityStore store = new VehicleIdentityStore(MainActivity.this);
            if (service != null) {
                service.setWifiPauseEnabled(isChecked);
            } else {
                store.setWifiPauseEnabled(isChecked);
            }
            if (isChecked) {
                if (!WifiSsidReader.hasSsidPermission(MainActivity.this)) {
                    Toast.makeText(MainActivity.this,
                            "读取 Wi-Fi 名称需要定位权限，请在弹窗中允许", Toast.LENGTH_LONG).show();
                    requestWifiSsidPermission();
                } else if (!WifiSsidReader.isLocationEnabled(MainActivity.this)) {
                    Toast.makeText(MainActivity.this,
                            "系统定位已关闭，系统会隐藏 Wi-Fi 名称；请打开定位后再使用", Toast.LENGTH_LONG).show();
                }
                if (store.getWifiPauseSsids().isEmpty()) {
                    Toast.makeText(MainActivity.this,
                            "请先添加至少一个 Wi-Fi 名称，否则不会暂停扫描", Toast.LENGTH_LONG).show();
                }
            }
            refreshUi();
        });
        addSwitchRow(wifiCard, "连接指定 Wi-Fi 时暂停扫描",
                "稳定连接名单内 Wi-Fi 且车辆安静时停止蓝牙扫描；保留每 15~30 秒短探测，离开 Wi-Fi 或见车立即恢复",
                wifiPauseSwitch, false);
        wifiPauseStatusView = text("正在读取 Wi-Fi 状态…", 12, COLOR_MUTED, Typeface.NORMAL);
        wifiPauseStatusView.setLineSpacing(dp(2), 1.08f);
        wifiCard.addView(wifiPauseStatusView, supportLp());
        LinearLayout wifiActionRow = new LinearLayout(this);
        wifiActionRow.setOrientation(LinearLayout.HORIZONTAL);
        wifiPauseAddButton = tonalButton("记录当前 Wi-Fi");
        wifiPauseAddButton.setOnClickListener(v -> addCurrentWifiToPauseList());
        wifiPauseManageButton = outlinedButton("管理名单（多选）");
        wifiPauseManageButton.setOnClickListener(v -> showWifiPauseListDialog());
        LinearLayout.LayoutParams wifiAddLp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        LinearLayout.LayoutParams wifiManageLp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        wifiManageLp.leftMargin = dp(8);
        wifiActionRow.addView(wifiPauseAddButton, wifiAddLp);
        wifiActionRow.addView(wifiPauseManageButton, wifiManageLp);
        LinearLayout.LayoutParams wifiRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        wifiRowLp.topMargin = dp(10);
        wifiCard.addView(wifiActionRow, wifiRowLp);
        wifiCard.addView(text("读取 Wi-Fi 名称需要精确定位权限并开启系统定位；本应用只比较名称，"
                + "不保存或上传位置与周边网络列表。名单可添加多个 Wi-Fi。",
                12, COLOR_MUTED, Typeface.NORMAL), supportLp());

        // ===== 通道 2：附近存在指定 Wi-Fi（不必连接）=====
        View nearbyDivider = new View(this);
        nearbyDivider.setBackgroundColor(COLOR_OUTLINE);
        LinearLayout.LayoutParams nearbyDividerLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        nearbyDividerLp.topMargin = dp(14);
        nearbyDividerLp.bottomMargin = dp(12);
        wifiCard.addView(nearbyDivider, nearbyDividerLp);
        wifiNearbySwitch = switchToggle();
        settingSwitches = true;
        wifiNearbySwitch.setChecked(new VehicleIdentityStore(this).isWifiNearbyPauseEnabled());
        settingSwitches = false;
        wifiNearbySwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (settingSwitches) return;
            VehicleIdentityStore store = new VehicleIdentityStore(MainActivity.this);
            if (service != null) {
                service.setWifiNearbyEnabled(isChecked);
            } else {
                store.setWifiNearbyPauseEnabled(isChecked);
            }
            if (isChecked) {
                if (!ensureWifiNearbyReady()) {
                    // 权限缺失时 ensure 已发起申请；避免开关看起来已开启却不生效。
                    if (wifiNearbySwitch != null && !WifiNearbyScanner.hasScanPermission(MainActivity.this)) {
                        settingSwitches = true;
                        wifiNearbySwitch.setChecked(false);
                        settingSwitches = false;
                        if (service != null) {
                            service.setWifiNearbyEnabled(false);
                        } else {
                            store.setWifiNearbyPauseEnabled(false);
                        }
                    }
                } else if (store.getWifiNearbySsids().isEmpty()) {
                    Toast.makeText(MainActivity.this,
                            "请先添加至少一个 Wi-Fi 名称，否则不会因周边网络暂停扫描",
                            Toast.LENGTH_LONG).show();
                }
            }
            refreshUi();
        });
        addSwitchRow(wifiCard, "附近有指定 Wi-Fi 时暂停扫描",
                "不必连接：周边出现名单内 Wi-Fi 时认为不在车辆旁，暂停连续扫描（保留低频短探测）",
                wifiNearbySwitch, false);
        wifiNearbyStatusView = text("正在读取周边 Wi-Fi…", 12, COLOR_MUTED, Typeface.NORMAL);
        wifiNearbyStatusView.setLineSpacing(dp(2), 1.08f);
        wifiCard.addView(wifiNearbyStatusView, supportLp());
        LinearLayout nearbyActionRow = new LinearLayout(this);
        nearbyActionRow.setOrientation(LinearLayout.HORIZONTAL);
        wifiNearbyAddButton = tonalButton("记录当前 Wi-Fi（附近）");
        wifiNearbyAddButton.setOnClickListener(v -> addCurrentNearbyWifi());
        wifiNearbyManageButton = outlinedButton("管理附近名单");
        wifiNearbyManageButton.setOnClickListener(v -> showWifiNearbyListDialog());
        LinearLayout.LayoutParams nearbyAddLp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        LinearLayout.LayoutParams nearbyManageLp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        nearbyManageLp.leftMargin = dp(8);
        nearbyActionRow.addView(wifiNearbyAddButton, nearbyAddLp);
        nearbyActionRow.addView(wifiNearbyManageButton, nearbyManageLp);
        LinearLayout.LayoutParams nearbyRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nearbyRowLp.topMargin = dp(10);
        wifiCard.addView(nearbyActionRow, nearbyRowLp);
        wifiCard.addView(text("该判定是尽力而为：受系统扫描缓存、定位权限与同名 AP 影响。需要精确定位时"
                + "可记录当前 BSSID，排除隔壁同名网络。本应用不保存或上传周边网络列表。",
                12, COLOR_MUTED, Typeface.NORMAL), supportLp());
        controlsPage.addView(wifiCard, cardLp());

        addSection(controlsPage, "距离判定");
        LinearLayout thresholdCard = card();
        thresholdCard.addView(text("当前触发参数", 16, COLOR_TEXT, Typeface.BOLD));
        thresholdView = text("", 14, COLOR_TEXT, Typeface.NORMAL);
        LinearLayout.LayoutParams thresholdLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        thresholdLp.topMargin = dp(10);
        thresholdCard.addView(thresholdView, thresholdLp);
        thresholdSourceView = text("", 12, COLOR_PRIMARY, Typeface.BOLD);
        LinearLayout.LayoutParams sourceLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sourceLp.topMargin = dp(8);
        thresholdCard.addView(thresholdSourceView, sourceLp);
        thresholdDefaultsView = text("项目默认（仅辅助填充，不会自动应用）：\n"
                + ThresholdSettingsForm.defaultsSummary(), 12, COLOR_MUTED, Typeface.NORMAL);
        LinearLayout.LayoutParams defaultsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        defaultsLp.topMargin = dp(10);
        thresholdCard.addView(thresholdDefaultsView, defaultsLp);
        Button customThresholdBtn = tonalButton("调整连接 / 解锁 / 上锁参数");
        customThresholdBtn.setOnClickListener(v -> promptCustomThresholds());
        thresholdCard.addView(customThresholdBtn, buttonLp());
        thresholdCard.addView(text("连接阈值只提前唤醒官方 App，不会直接解锁；RSSI 不对应固定米数，调整后立即生效。",
                12, COLOR_MUTED, Typeface.NORMAL), supportLp());
        controlsPage.addView(thresholdCard, cardLp());

        addSection(controlsPage, "安全边界");
        LinearLayout safetyCard = card();
        safetyCard.addView(text("宁可少动作，也不在车旁误锁", 15, COLOR_TEXT, Typeface.BOLD));
        safetyCard.addView(text(
                "服务总开关关闭、插线禁控、行驶保护或官方钥匙未就绪时，不会发送车锁命令。"
                        + "手动操作也受这些保护约束。",
                13, COLOR_MUTED, Typeface.NORMAL), supportLp());
        controlsPage.addView(safetyCard, cardLp());
    }

    private void buildMaintenanceContent() {
        addSection(maintenancePage, "官方客户端与兼容");
        LinearLayout officialCard = card();
        officialCard.addView(text("多品牌兼容状态", 17, COLOR_TEXT, Typeface.BOLD));
        officialClientsDetailView = text("正在检测吉利 / 银河 / 领克 / 几何 App...", 13, COLOR_MUTED, Typeface.NORMAL);
        officialClientsDetailView.setLineSpacing(dp(2), 1.08f);
        officialCard.addView(officialClientsDetailView, supportLp());
        Button maintManageGarageBtn = tonalButton("添加车型或切换官方端");
        maintManageGarageBtn.setOnClickListener(v -> promptAddOrEditVehicle(null));
        officialCard.addView(maintManageGarageBtn, buttonLp());
        Button firstConnectGuideBtn = outlinedButton("打开首次连接引导");
        firstConnectGuideBtn.setOnClickListener(v ->
                startActivity(new Intent(MainActivity.this, FirstConnectGuideActivity.class)));
        officialCard.addView(firstConnectGuideBtn, buttonLp());
        maintenancePage.addView(officialCard, cardLp());

        addSection(maintenancePage, "授权与系统");
        LinearLayout permissionCard = card();
        permissionCard.addView(text("授权与运行全检", 17, COLOR_TEXT, Typeface.BOLD));
        permissionView = text("正在读取权限与运行状态...", 13, COLOR_MUTED, Typeface.NORMAL);
        permissionCard.addView(permissionView, supportLp());
        permissionGuideButton = tonalButton("打开授权与运行全检");
        permissionGuideButton.setOnClickListener(v ->
                startActivity(new Intent(MainActivity.this, PermissionGuideActivity.class)));
        permissionCard.addView(permissionGuideButton, buttonLp());
        maintenancePage.addView(permissionCard, cardLp());

        addSection(maintenancePage, "官方小组件备用控制（可选）");
        LinearLayout widgetCard = card();
        widgetCard.addView(text("通知栏按钮仍是主路径", 17, COLOR_TEXT, Typeface.BOLD));
        widgetCard.addView(text("小组件只作为备用 token。它没有独立解锁/上锁命令，官方 LOCK 控件是状态切换；锁态未知或过期时绝不发送。",
                13, COLOR_MUTED, Typeface.NORMAL), supportLp());
        widgetFallbackStatusView = text("读取官方小组件状态...", 13, COLOR_MUTED, Typeface.NORMAL);
        widgetFallbackStatusView.setLineSpacing(dp(2), 1.06f);
        widgetCard.addView(widgetFallbackStatusView, supportLp());
        widgetFallbackSwitch = switchToggle();
        settingWidgetSwitch = true;
        widgetFallbackSwitch.setChecked(new VehicleIdentityStore(this).isWidgetFallbackEnabled());
        settingWidgetSwitch = false;
        widgetFallbackSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (settingWidgetSwitch) return;
            new VehicleIdentityStore(MainActivity.this).setWidgetFallbackEnabled(isChecked);
            if (isChecked) {
                WidgetTokenBridge.enableAndStart(MainActivity.this);
            } else {
                WidgetTokenBridge.stopAndDelete(MainActivity.this);
            }
            refreshUi();
        });
        addSwitchRow(widgetCard, "启用官方小组件备用控制",
                "默认关闭；启用后仍需由你手动绑定并选择车辆，不会覆盖四项触发参数",
                widgetFallbackSwitch, false);
        widgetBindButton = tonalButton("绑定官方小组件（系统确认）");
        widgetBindButton.setContentDescription("打开 Android 系统绑定页面，手动允许本应用绑定银河官方小组件");
        widgetBindButton.setOnClickListener(v -> requestWidgetBinding());
        widgetCard.addView(widgetBindButton, buttonLp());
        widgetConfigureButton = outlinedButton("打开官方小组件配置");
        widgetConfigureButton.setContentDescription("打开银河官方小组件配置页，由你手动选择车辆和车锁控件");
        widgetConfigureButton.setOnClickListener(v -> openWidgetConfiguration());
        widgetCard.addView(widgetConfigureButton, buttonLp());
        widgetCard.addView(text("绑定和车辆选择都由你手动完成；本应用不会自动打开官方 App 或替你点击控件。",
                11, COLOR_MUTED, Typeface.NORMAL), supportLp());
        maintenancePage.addView(widgetCard, cardLp());

        addSection(maintenancePage, "本车识别");
        LinearLayout identityCard = card();
        identityCard.addView(text("本车身份", 16, COLOR_TEXT, Typeface.BOLD));
        identityView = text("", 13, COLOR_MUTED, Typeface.NORMAL);
        identityCard.addView(identityView, supportLp());
        Button bindSuffixButton = outlinedButton("设置本车尾号匹配（可选）");
        bindSuffixButton.setOnClickListener(v -> promptBindByVinSuffix());
        identityCard.addView(bindSuffixButton, buttonLp());
        Button compatibilityButton = tonalButton("上报车型兼容问题");
        compatibilityButton.setContentDescription("临时抓取十秒原始蓝牙广播并上传，需填写具体异常");
        compatibilityButton.setOnClickListener(v -> promptLogUpload(true));
        identityCard.addView(compatibilityButton, buttonLp());
        Button resetButton = dangerOutlinedButton("重新学习本车");
        resetButton.setOnClickListener(v -> confirmResetIdentity());
        identityCard.addView(resetButton, buttonLp());
        maintenancePage.addView(identityCard, cardLp());

        addSection(maintenancePage, "应用维护");
        LinearLayout updateCard = card();
        updateCard.addView(text("应用更新", 17, COLOR_TEXT, Typeface.BOLD));
        updateStatusView = text("读取更新状态...", 13, COLOR_MUTED, Typeface.NORMAL);
        updateCard.addView(updateStatusView, supportLp());
        autoUpdateSwitch = switchToggle();
        settingUpdateSwitch = true;
        autoUpdateSwitch.setChecked(UpdateManager.isAutoEnabled(this));
        settingUpdateSwitch = false;
        autoUpdateSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (settingUpdateSwitch) return;
            UpdateManager.setAutoEnabled(this, isChecked);
            if (isChecked) UpdateManager.maybeAutoCheck(this);
            refreshUi();
        });
        betaUpdateSwitch = switchToggle();
        settingUpdateSwitch = true;
        betaUpdateSwitch.setChecked(UpdateManager.isBetaChannelEnabled(this));
        settingUpdateSwitch = false;
        betaUpdateSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (settingUpdateSwitch) return;
            if (isChecked && !UpdateManager.hasBetaToken(this)) {
                settingUpdateSwitch = true;
                betaUpdateSwitch.setChecked(false);
                settingUpdateSwitch = false;
                promptBetaToken(true);
                return;
            }
            UpdateManager.setBetaChannelEnabled(this, isChecked);
            if (isChecked) UpdateManager.checkNow(this, true);
            refreshUi();
        });
        addDivider(updateCard);
        addSwitchRow(updateCard, "自动检查更新", "正式通道每 1 小时；测试通道每 2 分钟",
                autoUpdateSwitch, false);
        addSwitchRow(updateCard, "测试通道",
                "仅本机：需要粘贴私有 beta 访问令牌；公开 APK 不含令牌，其他人无法下载",
                betaUpdateSwitch, true);
        Button betaTokenButton = outlinedButton("设置/更换测试令牌");
        betaTokenButton.setOnClickListener(v -> promptBetaToken(false));
        updateCard.addView(betaTokenButton, buttonLp());
        updateActionButton = tonalButton("立即检查更新");
        updateActionButton.setOnClickListener(v -> handleUpdateAction());
        updateCard.addView(updateActionButton, buttonLp());
        updateCard.addView(text(
                "正式通道走 Cloudflare/GitHub；测试通道只从私有 beta 源下载，且只有白名单 UID 可访问。"
                        + "安装前校验 SHA-256、包名、构建号和当前签名。",
                12, COLOR_MUTED, Typeface.NORMAL), supportLp());
        maintenancePage.addView(updateCard, cardLp());

        addSection(maintenancePage, "诊断工具");
        LinearLayout rssiChartCard = card();
        rssiChartCard.addView(text("蓝牙信号实时曲线", 16, COLOR_TEXT, Typeface.BOLD));
        rssiChartView = new RssiChartView(this);
        LinearLayout.LayoutParams chartLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(190));
        chartLp.topMargin = dp(10);
        rssiChartCard.addView(rssiChartView, chartLp);
        rssiChartSummaryView = text("等待服务绑定", 12, COLOR_MUTED, Typeface.NORMAL);
        LinearLayout.LayoutParams chartSummaryLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        chartSummaryLp.topMargin = dp(8);
        rssiChartCard.addView(rssiChartSummaryView, chartSummaryLp);
        rssiChartCard.addView(text("蓝线原始 RSSI · 黄线平滑 RSSI · 绿/红虚线为解锁/上锁阈值",
                11, COLOR_MUTED, Typeface.NORMAL), supportLp());
        maintenancePage.addView(rssiChartCard, cardLp());

        LinearLayout rangingCard = card();
        rangingCard.addView(text("Android 16 实时测距（实验）", 16, COLOR_TEXT, Typeface.BOLD));
        rangingDistanceView = text("--", 44, COLOR_TEXT, Typeface.BOLD);
        LinearLayout.LayoutParams rangingDistanceLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rangingDistanceLp.topMargin = dp(4);
        rangingCard.addView(rangingDistanceView, rangingDistanceLp);
        rangingBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        rangingBar.setMax(1000);
        rangingBar.setProgress(0);
        rangingBar.setIndeterminate(false);
        rangingBar.setProgressTintList(ColorStateList.valueOf(COLOR_PRIMARY));
        rangingBar.setProgressBackgroundTintList(ColorStateList.valueOf(COLOR_SURFACE_HIGH));
        LinearLayout.LayoutParams rangingBarLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(10));
        rangingBarLp.topMargin = dp(6);
        rangingCard.addView(rangingBar, rangingBarLp);
        rangingDetailView = text("尚未开始实时测距", 12, COLOR_MUTED, Typeface.NORMAL);
        rangingDetailView.setLineSpacing(dp(2), 1.08f);
        rangingCard.addView(rangingDetailView, supportLp());
        rangingButton = tonalButton("开始实时测距");
        rangingButton.setOnClickListener(v -> toggleRanging());
        rangingCard.addView(rangingButton, buttonLp());
        rangingCard.addView(text("需要 Android 16、系统 RANGING_SERVICE 与测距权限。测距会占用蓝牙扫描，建议停车调试时开启。"
                        + (RangingDisplayPolicy.isOemBlocked(Build.MANUFACTURER, Build.BRAND, Build.MODEL)
                        ? "\n此设备系统测距服务存在系统进程重启风险，已禁用。"
                        : " 同一地址 2 分钟内不可重复注册，失败后自动冷却 5 分钟。"),
                11, COLOR_MUTED, Typeface.NORMAL), supportLp());
        maintenancePage.addView(rangingCard, cardLp());

        LinearLayout unlockTraceCard = card();
        unlockTraceCard.addView(text("最近解锁链路", 16, COLOR_TEXT, Typeface.BOLD));
        unlockTraceView = text("尚无本车链路", 12, COLOR_MUTED, Typeface.NORMAL);
        unlockTraceView.setTypeface(Typeface.MONOSPACE);
        unlockTraceView.setLineSpacing(dp(2), 1.08f);
        unlockTraceCard.addView(unlockTraceView, supportLp());
        unlockTraceCard.addView(text("从真实广播采集时间起算；阶段括号内为相对上一阶段的增量。",
                11, COLOR_MUTED, Typeface.NORMAL), supportLp());
        maintenancePage.addView(unlockTraceCard, cardLp());

        LinearLayout capabilityCard = card();
        capabilityCard.addView(text("蓝牙能力与链路实验", 16, COLOR_TEXT, Typeface.BOLD));
        bluetoothCapabilityView = text("读取控制器能力…", 12, COLOR_MUTED, Typeface.NORMAL);
        bluetoothCapabilityView.setLineSpacing(dp(2), 1.08f);
        capabilityCard.addView(bluetoothCapabilityView, supportLp());
        try2mPhySwitch = switchToggle();
        settingSwitches = true;
        try2mPhySwitch.setChecked(new VehicleIdentityStore(this).isTry2mPhyEnabled());
        settingSwitches = false;
        try2mPhySwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (settingSwitches) return;
            if (service != null) service.setTry2mPhy(isChecked);
            else new VehicleIdentityStore(MainActivity.this).setTry2mPhyEnabled(isChecked);
            refreshUi();
        });
        addSwitchRow(capabilityCard, "连接后尝试 2M PHY（实验）",
                "控制器和车端都支持时才生效，失败会保持 1M", try2mPhySwitch, false);
        maintenancePage.addView(capabilityCard, cardLp());

        LinearLayout broadcastPeriodCard = card();
        broadcastPeriodCard.addView(text("本车广播周期（临时测试）", 16, COLOR_TEXT, Typeface.BOLD));
        broadcastPeriodStatusView = text("尚未测试", 12, COLOR_MUTED, Typeface.NORMAL);
        broadcastPeriodStatusView.setLineSpacing(dp(2), 1.08f);
        broadcastPeriodCard.addView(broadcastPeriodStatusView, supportLp());
        broadcastPeriodButton = tonalButton("测试本车广播周期 20 秒");
        broadcastPeriodButton.setOnClickListener(v -> toggleBroadcastPeriodProbe());
        broadcastPeriodCard.addView(broadcastPeriodButton, buttonLp());
        broadcastPeriodCard.addView(text(
                "测试期间临时暂停自动唤醒与车控，避免银河连接后车机停播；只统计已识别本车广播，5ms内重复回调按一次事件处理。",
                11, COLOR_MUTED, Typeface.NORMAL), supportLp());
        maintenancePage.addView(broadcastPeriodCard, cardLp());

        LinearLayout companionAuxCard = card();
        companionAuxCard.addView(text("系统级辅助（防休眠）", 16, COLOR_TEXT, Typeface.BOLD));
        companionAuxStatusView = text("读取系统伴生设备状态…", 12, COLOR_MUTED, Typeface.NORMAL);
        companionAuxStatusView.setLineSpacing(dp(2), 1.08f);
        companionAuxCard.addView(companionAuxStatusView, supportLp());
        companionAuxButton = tonalButton("关联车机伴生设备");
        companionAuxButton.setOnClickListener(v -> manageCompanionAux());
        companionAuxCard.addView(companionAuxButton, buttonLp());
        companionAuxCard.addView(text(
                "Android 12+：系统代扫作为第二路广播输入；完成一次系统关联后，可申请后台运行/联网豁免并观察车机出现。不会替代银河 DK 鉴权。",
                11, COLOR_MUTED, Typeface.NORMAL), supportLp());
        maintenancePage.addView(companionAuxCard, cardLp());

        LinearLayout runtimeCard = card();
        runtimeCard.addView(text("运行详情", 16, COLOR_TEXT, Typeface.BOLD));
        statusView = text("", 12, COLOR_MUTED, Typeface.NORMAL);
        statusView.setLineSpacing(dp(2), 1.08f);
        runtimeCard.addView(statusView, supportLp());
        maintenancePage.addView(runtimeCard, cardLp());

        LinearLayout vehicleParamCard = card();
        vehicleParamCard.addView(text("车机参数（只读）", 16, COLOR_TEXT, Typeface.BOLD));
        vehicleParamView = text("等待读取官方 AIDL...", 12, COLOR_MUTED, Typeface.NORMAL);
        vehicleParamCard.addView(vehicleParamView, supportLp());
        Button refreshVehicleParamButton = outlinedButton("重新读取车机参数");
        refreshVehicleParamButton.setOnClickListener(v -> {
            parameterProbe.queryReadOnly();
            refreshUi();
        });
        vehicleParamCard.addView(refreshVehicleParamButton, buttonLp());
        vehicleParamCard.addView(text("只读查询 PE 状态、车况和标定；不修改任何车机参数。",
                11, COLOR_MUTED, Typeface.NORMAL), supportLp());
        maintenancePage.addView(vehicleParamCard, cardLp());

        LinearLayout logCard = card();
        logCard.addView(text("最近关键日志", 16, COLOR_TEXT, Typeface.BOLD));
        logView = text("", 10, COLOR_MUTED, Typeface.NORMAL);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setLineSpacing(0f, 1.18f);
        logView.setMaxLines(12);
        logCard.addView(logView, supportLp());
        deviceUidView = text("本机日志UID：" + DeviceUid.get(this), 12, COLOR_TEXT, Typeface.BOLD);
        deviceUidView.setTextIsSelectable(true);
        logCard.addView(deviceUidView, supportLp());
        uploadLogStatusView = text("日志上传：仅点击后上传，服务端保留90天", 12, COLOR_MUTED, Typeface.NORMAL);
        uploadLogStatusView.setTextIsSelectable(true);
        logCard.addView(uploadLogStatusView, supportLp());
        uploadLogButton = filledButton("上传排查日志给开发者");
        uploadLogButton.setContentDescription("手动生成脱敏日志并上传到 geelylog 服务，自动附带最近三次解闭锁动作快照");
        uploadLogButton.setOnClickListener(view -> promptLogUpload(false));
        logCard.addView(uploadLogButton, buttonLp());
        logCard.addView(text("只上传当前诊断ZIP、最近3次解闭锁动作快照、版本与机型；不含账号、VIN、蓝牙MAC或钥匙密钥。可附问题描述。",
                11, COLOR_MUTED, Typeface.NORMAL), supportLp());
        exportLogButton = tonalButton("导出排查日志（ZIP）");
        exportLogButton.setContentDescription("手动导出当前完整日志；解锁和上锁还会自动保存最近三分钟快照");
        exportLogButton.setOnClickListener(view -> chooseLogExportDestination());
        logCard.addView(exportLogButton, buttonLp());
        actionSnapshotStatusView = text("自动动作快照：读取中", 12, COLOR_MUTED, Typeface.NORMAL);
        logCard.addView(actionSnapshotStatusView, supportLp());
        exportActionSnapshotsButton = outlinedButton("导出全部动作快照（ZIP）");
        exportActionSnapshotsButton.setOnClickListener(view -> chooseActionSnapshotExportDestination());
        exportActionSnapshotsButton.setContentDescription("导出最多100个自动保存的解锁或上锁前三分钟快照");
        logCard.addView(exportActionSnapshotsButton, buttonLp());
        Button clearLogBtn = outlinedButton("清空日志");
        clearLogBtn.setOnClickListener(v -> {
            if (service != null) {
                service.clearLogs();
                refreshUi();
            }
        });
        logCard.addView(clearLogBtn, buttonLp());
        maintenancePage.addView(logCard, cardLp());
        refreshUploadStatus();

        addSection(maintenancePage, "关于");
        LinearLayout aboutCard = card();
        aboutCard.addView(text("吉利无感钥匙", 15, COLOR_TEXT, Typeface.BOLD));
        TextView version = text(installedVersionLabel(), 12, COLOR_MUTED, Typeface.NORMAL);
        version.setTextIsSelectable(true);
        aboutCard.addView(version, supportLp());
        maintenancePage.addView(aboutCard, cardLp());
    }

    private LinearLayout buildBottomNavigation() {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(COLOR_BG);
        View divider = new View(this);
        divider.setBackgroundColor(COLOR_OUTLINE);
        outer.addView(divider, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER);
        bar.setPadding(dp(10), dp(6), dp(10), dp(8));

        NavItemView overview = navItem(R.drawable.ic_nav_overview, "概览");
        NavItemView controls = navItem(R.drawable.ic_nav_controls, "控制");
        NavItemView maintenance = navItem(R.drawable.ic_nav_maintenance, "维护");
        overviewTab = overview.container;
        overviewTabIconContainer = overview.iconContainer;
        overviewTabIcon = overview.icon;
        overviewTabLabel = overview.label;
        controlsTab = controls.container;
        controlsTabIconContainer = controls.iconContainer;
        controlsTabIcon = controls.icon;
        controlsTabLabel = controls.label;
        maintenanceTab = maintenance.container;
        maintenanceTabIconContainer = maintenance.iconContainer;
        maintenanceTabIcon = maintenance.icon;
        maintenanceTabLabel = maintenance.label;
        maintenanceBadge = maintenance.badge;
        overviewTab.setOnClickListener(v -> setTab(TAB_OVERVIEW));
        controlsTab.setOnClickListener(v -> setTab(TAB_CONTROLS));
        maintenanceTab.setOnClickListener(v -> setTab(TAB_MAINTENANCE));
        bar.addView(overviewTab, new LinearLayout.LayoutParams(0, dp(58), 1f));
        bar.addView(controlsTab, new LinearLayout.LayoutParams(0, dp(58), 1f));
        bar.addView(maintenanceTab, new LinearLayout.LayoutParams(0, dp(58), 1f));
        outer.addView(bar);
        return outer;
    }

    private NavItemView navItem(int iconRes, String labelText) {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setGravity(Gravity.CENTER);
        container.setClickable(true);
        container.setFocusable(true);
        container.setContentDescription(labelText);
        container.setPadding(dp(8), dp(5), dp(8), dp(5));

        FrameLayout iconHolder = new FrameLayout(this);
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(dp(24), dp(24));
        iconLp.gravity = Gravity.CENTER;
        iconHolder.addView(icon, iconLp);
        View badge = new View(this);
        badge.setBackground(roundedBackground(COLOR_RED, 999));
        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(dp(8), dp(8));
        badgeLp.gravity = Gravity.END | Gravity.TOP;
        badge.setVisibility(View.GONE);
        iconHolder.addView(badge, badgeLp);
        container.addView(iconHolder, new LinearLayout.LayoutParams(dp(58), dp(32)));

        TextView label = text(labelText, 11, COLOR_MUTED, Typeface.BOLD);
        label.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        labelLp.topMargin = dp(3);
        container.addView(label, labelLp);
        return new NavItemView(container, iconHolder, icon, label, badge);
    }

    private void setTab(int tab) {
        activeTab = tab;
        overviewPage.setVisibility(tab == TAB_OVERVIEW ? View.VISIBLE : View.GONE);
        controlsPage.setVisibility(tab == TAB_CONTROLS ? View.VISIBLE : View.GONE);
        maintenancePage.setVisibility(tab == TAB_MAINTENANCE ? View.VISIBLE : View.GONE);
        styleNavItem(overviewTab, overviewTabIconContainer, overviewTabIcon, overviewTabLabel,
                tab == TAB_OVERVIEW);
        styleNavItem(controlsTab, controlsTabIconContainer, controlsTabIcon, controlsTabLabel,
                tab == TAB_CONTROLS);
        styleNavItem(maintenanceTab, maintenanceTabIconContainer, maintenanceTabIcon, maintenanceTabLabel,
                tab == TAB_MAINTENANCE);
        if (tab != TAB_MAINTENANCE) stopRanging("切换页面");
        refreshRangingAvailability();
        if (mainScrollView != null) mainScrollView.scrollTo(0, 0);
    }

    private void styleNavItem(LinearLayout item, FrameLayout iconContainer,
                              ImageView icon, TextView label, boolean selected) {
        item.setBackground(null);
        iconContainer.setBackground(selected
                ? roundedBackground(COLOR_PRIMARY_CONTAINER, 999) : null);
        icon.setColorFilter(selected ? COLOR_PRIMARY : COLOR_MUTED);
        label.setTextColor(selected ? COLOR_PRIMARY : COLOR_MUTED);
    }

    private static final class NavItemView {
        final LinearLayout container;
        final FrameLayout iconContainer;
        final ImageView icon;
        final TextView label;
        final View badge;

        NavItemView(LinearLayout container, FrameLayout iconContainer,
                    ImageView icon, TextView label, View badge) {
            this.container = container;
            this.iconContainer = iconContainer;
            this.icon = icon;
            this.label = label;
            this.badge = badge;
        }
    }

    private LinearLayout page() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return page;
    }

    private void addSection(LinearLayout parent, String title) {
        TextView label = text(title, 13, COLOR_PRIMARY, Typeface.BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(18);
        lp.bottomMargin = dp(8);
        parent.addView(label, lp);
    }

    /** 连续扫描口径只展示真实系统扫描启动时间，并附最近一次中断证据。 */
    private static String scanContinuityLine(PassiveKeyService.Status status) {
        if (status == null) return "连续扫描：等待服务绑定";
        if (!status.scanning) {
            String interrupted = status.lastScanInterruptedAtWallMs > 0L
                    ? " · 最近中断 " + formatWallTime(status.lastScanInterruptedAtWallMs)
                    + interruptReasonLabel(status.lastScanInterruptReason)
                    : "";
            return "连续扫描：当前未扫描" + interrupted;
        }
        String line = status.continuousScanStartedAtWallMs > 0L
                ? "连续扫描开始：" + formatWallTime(status.continuousScanStartedAtWallMs)
                + " · 已持续 " + formatDuration(Math.max(0L,
                System.currentTimeMillis() - status.continuousScanStartedAtWallMs))
                : "连续扫描：本次启动时间未知";
        if (status.lastScanInterruptedAtWallMs > 0L) {
            line += "\n最近中断：" + formatWallTime(status.lastScanInterruptedAtWallMs)
                    + interruptReasonLabel(status.lastScanInterruptReason);
        } else {
            line += "\n最近中断：本次启动以来未记录";
        }
        return line;
    }

    private static String formatWallTime(long wallMs) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date(wallMs));
    }

    private static String formatDuration(long durationMs) {
        long totalSeconds = Math.max(0L, durationMs) / 1000L;
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        return hours > 0L ? String.format(Locale.ROOT, "%d小时%02d分%02d秒", hours, minutes, seconds)
                : String.format(Locale.ROOT, "%d分%02d秒", minutes, seconds);
    }

    private static String interruptReasonLabel(String reason) {
        if (reason == null || reason.isEmpty()) return "";
        switch (reason) {
            case "SERVICE_DISABLED": return "（用户关闭总开关）";
            case "BLUETOOTH_OFF": return "（系统蓝牙关闭）";
            case "SERVICE_STOPPED": return "（服务停止）";
            case "COMPATIBILITY_CAPTURE_SWITCH": return "（兼容抓包切换）";
            case "HEALTH_RESTART": return "（扫描健康检查重建）";
            case "CONTROL_RECOVERY": return "（车控恢复扫描）";
            case "POWER_SAVE_MODE_SWITCH": return "（省电模式切换）";
            case "WIFI_PAUSE": return "（Wi-Fi 驻留暂停）";
            case "FILTER_OR_MODE_RECONFIGURE": return "（过滤/扫描模式调整）";
            default: return "（" + reason + "）";
        }
    }

    /** 刷新独立的官方连接、测距状态和已交付次数，不把尝试次数当作锁车成功。 */
    private void refreshUi() {
        boolean logBusy = logOperationBusy();
        if (exportLogButton != null) exportLogButton.setEnabled(!logBusy);
        if (uploadLogButton != null) uploadLogButton.setEnabled(!logBusy);
        PassiveKeyService.Status status = service != null ? service.getStatus() : null;
        updateRssiChart(status);
        refreshManualControls(status);
        boolean notificationAccess = KeyNotificationBridgeService.isNotificationListenerEnabled(this);
        boolean listenerConnected = KeyNotificationBridgeService.isListenerConnected();
        boolean notificationRuntimePermission = hasNotificationRuntimePermission();
        boolean batteryWhitelisted = isBatteryWhitelisted();
        boolean geelyInstalled = GeelyBridge.isGeelyInstalled(this);
        boolean btPermission = hasBluetoothPermissions();
        refreshLiveActivity(status, notificationAccess, listenerConnected);
        refreshActionSnapshotUi();
        refreshBroadcastPeriodProbe();
        refreshCompanionAuxUi();
        refreshLatencyUi(status);
        PermissionAudit.Result audit = PermissionAudit.evaluate(PermissionStatus.read(this, status));
        UpdateManager.Snapshot update = UpdateManager.snapshot(this);
        permissionView.setText(permissionCardText(audit));
        permissionGuideButton.setText(audit.essentialReady()
                ? "查看授权与运行全检"
                : "立即处理 " + audit.pendingRequired() + " 项");
        refreshUpdateUi(update);
        refreshWidgetUi(status);
        refreshWifiPauseUi(status);
        refreshWifiNearbyUi(status);
        refreshOverview(status, audit, update);
        refreshRecentControlHistory(status);

        if (status == null) {
            statusView.setText("服务：未绑定\n"
                    + "蓝牙权限：" + yesNo(btPermission) + "\n"
                    + "通知监听：" + notificationStatusText(notificationAccess, listenerConnected) + "\n"
                    + "系统通知权限：" + yesNo(notificationRuntimePermission) + "\n"
                    + "电池白名单：" + yesNo(batteryWhitelisted) + "\n"
                    + OfficialTarget.installedSummary(this));
            identityView.setText("等待服务启动");
            VehicleIdentityStore store = new VehicleIdentityStore(this);
            thresholdView.setText(ThresholdSettingsForm.configuredSummary(
                    store.getUnlockDbm(), store.getLockDbm(), store.getLockDwellMs(),
                    store.getConnectDbm()));
            thresholdSourceView.setText("当前配置：" + (store.hasCustomThresholds()
                    ? "用户自定义" : "项目默认"));
        } else {
            statusView.setText(
                    "服务总开关：" + (status.serviceEnabled ? "开启 (运行中)" : "已关闭 (完全停止操作)") + "\n"
                            + "蓝牙：" + (status.bluetoothOn ? "已开启" : "未开启")
                            + (status.scanning ? " · 扫描中" : "") + "\n"
                            + scanContinuityLine(status) + "\n"
                            + "官方端：" + OfficialBrandPolicy.displayNameForBrand(status.activeBrand)
                            + " (" + (status.geelyConnected ? "已连接" : "未连接") + ")\n"
                            + "车库启用：" + status.garageEnabledCount + "/" + status.garageCount + " 台"
                            + (status.multiCarAutoMode ? " · 多车自动" : "") + "\n"
                            + "鉴权观察：" + status.authObserver + "\n"
                            + "连接态 RSSI：" + (status.gattConnected ? "已挂载" : "未挂载") + "\n"
                            + "省电模式：" + (status.powerSaveEnabled
                                    ? ("已开启 (" + (status.powerSaveAwayIdle ? "离车降频 " : "近车全速 ")
                                    + status.scanPowerMode + ")")
                                    : "关闭 (标准全速 " + status.scanPowerMode + ")") + "\n"
                            + "Wi-Fi 省电：" + wifiPauseStatusLine(status)
                            + (status.currentWifiSsid.isEmpty() ? "" : " · " + status.currentWifiSsid)
                            + (status.wifiNearbyEnabled
                                    ? " · 附近判定 " + status.wifiNearbySsidCount + " 个"
                                    : "") + "\n"
                            + "蓝牙扫描：" + scanStateText(status) + "\n"
                            + "有线充电：" + (status.wiredCharging
                                    ? (status.blockWhenCharging ? "已插线 (禁控保护中)" : "已插线 (未禁控)")
                                    : "未插线") + "\n"
                            + "信号：" + (status.rssi > -127 ? status.rssi + " dBm" : "--")
                            + " · " + status.zone + "\n"
                            + "通知按钮：" + status.buttonDiag + "\n"
                            + "小组件备用：" + (status.widgetFallbackEnabled
                                    ? status.widgetStatus : "未启用（可选）") + "\n"
                            + "最近动作：" + status.lastAction + "\n"
                            + "指令已交付（解锁/上锁）：" + status.unlockCount + " / " + status.lockCount + "\n"
                            + "动作快照上限：" + DiagnosticSnapshotWindow.UPLOAD_RECENT_FILES
                            + " 次（随日志上传）"
            );

            if (status.identityLearned) {
                boolean observed = !VehicleLearningState.UNKNOWN.equals(status.learningSource)
                        && !VehicleLearningState.LEGACY.equals(status.learningSource)
                        && !VehicleLearningState.MANUAL.equals(status.learningSource);
                identityView.setText(
                        (observed ? "已学习：" : "已有本车配置：") + status.vehicleName + "\n"
                                + "地址：" + (status.vehicleAddress.isEmpty() ? "--" : status.vehicleAddress)
                                + "\n来源：" + VehicleLearningState.sourceLabel(status.learningSource)
                                + "\n" + status.learningMessage
                );
            } else {
                identityView.setText("尚未获取本车蓝牙地址\n"
                        + (status.vehicleName.isEmpty() ? "" : "待匹配：" + status.vehicleName + "\n")
                        + status.learningMessage);
            }

            settingSwitches = true;
            serviceMasterSwitch.setChecked(status.serviceEnabled);
            autoUnlockSwitch.setChecked(status.autoUnlock);
            autoLockSwitch.setChecked(status.autoLock);
            blockChargingSwitch.setChecked(status.blockWhenCharging);
            powerSaveSwitch.setChecked(status.powerSaveEnabled);
            if (wifiPauseSwitch != null) wifiPauseSwitch.setChecked(status.wifiPauseEnabled);
            unlockOnConnectSwitch.setChecked(status.unlockOnOfficialConnect);
            autoUnlockSwitch.setEnabled(status.serviceEnabled);
            autoLockSwitch.setEnabled(status.serviceEnabled);
            blockChargingSwitch.setEnabled(status.serviceEnabled);
            powerSaveSwitch.setEnabled(status.serviceEnabled);
            if (wifiPauseSwitch != null) wifiPauseSwitch.setEnabled(status.serviceEnabled);
            unlockOnConnectSwitch.setEnabled(status.serviceEnabled);
            settingSwitches = false;

            thresholdView.setText(ThresholdSettingsForm.configuredSummary(
                    status.unlockDbm, status.lockDbm, status.lockDwellMs, status.connectDbm));
            thresholdSourceView.setText("当前配置：" + (status.usingDefaultThresholds
                    ? "项目默认" : "用户自定义"));
            logView.setText(service.getLogText());
        }

        if (vehicleParamView != null) vehicleParamView.setText(VehicleParameterProbe.loadDisplay(this));
    }

    /**
     * 输入/更换测试通道令牌。
     *
     * 令牌只保存在本机；公开 APK 不包含它，因此即使 UID 被看到也无法下载 beta。
     */
    private void promptBetaToken(boolean enableAfter) {
        EditText input = new EditText(this);
        input.setHint("粘贴 ~/.geely-beta.env 里的 BETA_CLIENT_TOKEN");
        input.setSingleLine(true);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        String current = UpdateManager.getBetaToken(this);
        if (!current.isEmpty()) input.setText(current);
        new AlertDialog.Builder(this)
                .setTitle("测试通道访问令牌")
                .setMessage("令牌只保存在本机，请勿发到公开群聊或截图。公开 APK 不含该令牌；"
                        + "即使别人知道你的 UID，没有令牌也无法读取 beta。")
                .setView(input)
                .setNegativeButton("取消", (dialog, which) -> refreshUi())
                .setPositiveButton("保存", (dialog, which) -> {
                    String token = input.getText() == null ? "" : input.getText().toString().trim();
                    if (token.isEmpty()) {
                        Toast.makeText(this, "令牌不能为空", Toast.LENGTH_SHORT).show();
                        refreshUi();
                        return;
                    }
                    UpdateManager.setBetaToken(this, token);
                    if (enableAfter) {
                        UpdateManager.setBetaChannelEnabled(this, true);
                    }
                    UpdateManager.checkNow(this, true);
                    refreshUi();
                })
                .show();
    }

    /** 更新卡只显示当前真实状态；自动检查默认开启，周期固定为一小时。 */
    private void refreshUpdateUi(UpdateManager.Snapshot update) {
        if (updateStatusView == null || updateActionButton == null || autoUpdateSwitch == null) return;
        settingUpdateSwitch = true;
        autoUpdateSwitch.setChecked(UpdateManager.isAutoEnabled(this));
        if (betaUpdateSwitch != null) {
            betaUpdateSwitch.setChecked(UpdateManager.isBetaChannelEnabled(this));
        }
        settingUpdateSwitch = false;
        String checked = update.lastCheckAtMs <= 0L ? "尚未检查"
                : "上次检查：" + new SimpleDateFormat("MM-dd HH:mm", Locale.ROOT)
                .format(new Date(update.lastCheckAtMs));
        updateStatusView.setText(update.status + "\n" + checked);
        if (update.checking) {
            updateActionButton.setText("正在检查更新…");
            updateActionButton.setEnabled(false);
        } else if (update.downloading) {
            updateActionButton.setText("正在下载更新…");
            updateActionButton.setEnabled(false);
        } else if (update.updateReady) {
            updateActionButton.setText("安装 v" + update.downloadedVersionName);
            updateActionButton.setEnabled(true);
        } else {
            updateActionButton.setText("立即检查更新");
            updateActionButton.setEnabled(true);
        }
    }

    /** 小组件状态只展示真实绑定、token 和锁态，不把“保存过开关”误报为可用。 */
    private void refreshWidgetUi(PassiveKeyService.Status status) {
        if (widgetFallbackSwitch == null || widgetFallbackStatusView == null
                || widgetBindButton == null || widgetConfigureButton == null) return;
        VehicleIdentityStore store = new VehicleIdentityStore(this);
        boolean enabled = store.isWidgetFallbackEnabled();
        settingWidgetSwitch = true;
        widgetFallbackSwitch.setChecked(enabled);
        settingWidgetSwitch = false;
        widgetFallbackSwitch.setEnabled(true);

        String bridgeStatus = status != null && status.widgetStatus != null && !status.widgetStatus.isEmpty()
                ? status.widgetStatus : WidgetTokenBridge.getStatusText();
        boolean tokenReady = status != null ? status.widgetReady : WidgetTokenBridge.hasLockToken();
        String lockHint = status != null ? status.widgetLockHint
                : (WidgetTokenBridge.getObservedLockHintAtMs()
                > KeyNotificationBridgeService.getLastObservedLockHintAtMs()
                ? WidgetTokenBridge.getObservedLockHint() : KeyNotificationBridgeService.getLastObservedLockHint());
        long lockHintAge = status != null ? status.widgetLockHintAgeMs
                : (Math.max(WidgetTokenBridge.getObservedLockHintAtMs(),
                KeyNotificationBridgeService.getLastObservedLockHintAtMs()) == 0L ? -1L
                : Math.max(0L, android.os.SystemClock.elapsedRealtime()
                - Math.max(WidgetTokenBridge.getObservedLockHintAtMs(),
                KeyNotificationBridgeService.getLastObservedLockHintAtMs())));
        String lockState;
        if ("LOCKED".equals(lockHint)) {
            lockState = "已上锁" + (lockHintAge >= 0L ? " · " + lockHintAge / 1000L + " 秒前" : "");
        } else if ("UNLOCKED".equals(lockHint)) {
            lockState = "已解锁" + (lockHintAge >= 0L ? " · " + lockHintAge / 1000L + " 秒前" : "");
        } else {
            lockState = "未知";
        }
        String lockSource = status != null && "WIDGET".equals(status.widgetLockHintSource)
                ? "（小组件图标）" : "";
        String line = enabled
                ? "绑定状态：" + bridgeStatus + "\n车锁 token：" + (tokenReady ? "已捕获" : "未捕获")
                + "\n官方锁态：" + lockState + lockSource
                : "默认关闭。通知按钮不可用时，只有你显式启用并完成绑定后才会考虑备用通道。";
        widgetFallbackStatusView.setText(line);
        widgetFallbackStatusView.setContentDescription("官方小组件备用状态。" + line.replace('\n', '。'));
        widgetBindButton.setEnabled(enabled);
        widgetBindButton.setText(!enabled ? "先启用小组件备用控制"
                : (tokenReady ? "重新绑定官方小组件" : "绑定官方小组件（系统确认）"));
        widgetConfigureButton.setEnabled(enabled && WidgetTokenBridge.isBound());
    }

    /** 由用户点击后才进入系统 AppWidget 绑定确认，不在后台静默申请。 */
    private void requestWidgetBinding() {
        if (!new VehicleIdentityStore(this).isWidgetFallbackEnabled()) {
            Toast.makeText(this, "请先启用官方小组件备用控制", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent bind = WidgetTokenBridge.buildBindIntent(this);
        if (bind == null) {
            String message = WidgetTokenBridge.isBound()
                    ? "官方小组件已绑定，可打开配置页选择车辆"
                    : "未找到对应官方小组件，请确认吉利汽车或银河 App 已安装并更新";
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            refreshUi();
            return;
        }
        try {
            startActivityForResult(bind, REQUEST_WIDGET_BIND);
        } catch (Throwable unavailable) {
            DiagnosticLog.bridgeError("Widget", "BIND_ACTIVITY_ERROR", unavailable);
            Toast.makeText(this, "无法打开系统小组件绑定页", Toast.LENGTH_LONG).show();
        }
    }

    /** 仅响应用户点击打开官方配置页；不替用户选择车辆或点击车锁控件。 */
    private void openWidgetConfiguration() {
        Intent configure = WidgetTokenBridge.buildConfigureIntent(this);
        if (configure != null) {
            try {
                startActivityForResult(configure, REQUEST_WIDGET_CONFIGURE);
                Toast.makeText(this, "请在官方配置页手动选择车辆和车锁控件，完成后返回", Toast.LENGTH_LONG).show();
                return;
            } catch (Throwable unavailable) {
                DiagnosticLog.bridgeError("Widget", "CONFIG_ACTIVITY_ERROR", unavailable);
            }
        }
        if (WidgetTokenBridge.openConfig(this)) {
            Toast.makeText(this, "请在官方配置页手动选择车辆和车锁控件，完成后返回", Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, "未读取到官方小组件配置入口（"
                    + WidgetTokenBridge.getLastDiagnostic() + "）", Toast.LENGTH_LONG).show();
        }
        refreshUi();
    }

    /** 顶部跨页面实时行为条：由服务阶段映射，不使用最近日志文本猜测。 */
    private void refreshLiveActivity(PassiveKeyService.Status status, boolean notificationAccess,
                                     boolean listenerConnected) {
        if (liveActivityCard == null) return;
        LiveActivity.Input input = new LiveActivity.Input();
        input.running = status != null && status.running;
        input.serviceEnabled = status != null && status.serviceEnabled;
        input.bluetoothOn = status != null && status.bluetoothOn;
        input.notificationAccess = notificationAccess;
        input.listenerConnected = listenerConnected;
        input.listenerDownMs = status != null ? status.listenerDownMs
                : KeyNotificationBridgeService.getListenerDownDurationMs();
        if (status == null) {
            currentLiveTrace = java.util.Collections.emptyList();
            renderLiveActivity(LiveActivity.resolve(input));
            return;
        }
        input.chargingBlocked = status.wiredCharging && status.blockWhenCharging;
        input.driving = status.driving;
        input.identityComplete = status.identityLearned;
        input.scanning = status.scanning;
        input.wifiPaused = status.wifiPaused;
        // 扫描停止的持续时长用于去抖：短探测窗口关闭、扫描器重建都会瞬时停扫，
        // 只有停够 SCAN_STOP_DEBOUNCE_MS 才认为是真的异常并显示“正在恢复扫描”。
        input.scanStoppedMs = (!status.scanning && status.lastScanInterruptedAtWallMs > 0L)
                ? Math.max(0L, System.currentTimeMillis() - status.lastScanInterruptedAtWallMs)
                : -1L;
        input.geelyConnected = status.geelyConnected;
        input.gattConnected = status.gattConnected;
        input.wakeActive = status.wakeActive;
        input.aclRecent = status.aclRecent;
        input.systemCarConnectedNoNotification = status.systemCarConnectedNoNotification;
        input.officialAppName = OfficialBrandPolicy.shortAppNameForPackage(status.activeOfficialPkg);
        input.signalFresh = status.rssi > -127 && status.rssi < 0 && status.lastSampleAgeMs >= 0L
                && status.lastSampleAgeMs <= 3000L;
        input.pendingUnlock = status.pendingAction == PassiveKeyLogic.Action.UNLOCK;
        input.pendingLock = status.pendingAction == PassiveKeyLogic.Action.LOCK;
        input.rssi = status.rssi;
        input.connectDbm = status.connectDbm;
        input.wakeAgeMs = status.wakeAgeMs;
        input.lastSentAgeMs = status.lastSentAgeMs;
        input.dispatchAgeMs = status.dispatchAgeMs;
        input.lastSentAction = status.lastSentAction;
        input.dispatchAction = status.dispatchAction;
        input.lastControlResult = status.lastControlResult;
        input.lastControlSource = status.lastControlSource;
        input.widgetFallbackEnabled = status.widgetFallbackEnabled;
        input.widgetReady = status.widgetReady;
        input.widgetStatus = status.widgetStatus;
        input.widgetDiagnostic = status.widgetDiagnostic;
        input.pendingWaitReason = status.pendingWaitReason;
        input.sampleDecision = status.sampleDecision;
        input.zone = status.zone;
        input.lockDwellElapsedMs = status.lockDwellElapsedMs;
        input.lockDwellMs = status.lockDwellMs;
        input.lockDwellSamples = status.lockDwellSamples;
        input.trace = status.liveTrace;
        currentLiveTrace = status.liveTrace;
        input.traceNowMs = status.liveTraceNowMs;
        renderLiveActivity(LiveActivity.resolve(input));
    }

    /** 用同一套颜色语义渲染进度、成功、保护和错误，保持顶部状态稳定可读。 */
    private void renderLiveActivity(LiveActivity.Result activity) {
        if (liveActivityCard == null || activity == null) return;
        lastLiveStage = activity.stage;
        int accent;
        int container;
        int badgeText;
        switch (activity.tone) {
            case SUCCESS:
                accent = COLOR_GREEN;
                container = COLOR_GREEN_CONTAINER;
                badgeText = COLOR_GREEN;
                break;
            case WARNING:
                accent = COLOR_AMBER;
                container = COLOR_AMBER_CONTAINER;
                badgeText = COLOR_AMBER;
                break;
            case ERROR:
                accent = COLOR_RED;
                container = COLOR_RED_CONTAINER;
                badgeText = COLOR_RED;
                break;
            case PROGRESS:
                accent = COLOR_PRIMARY;
                container = COLOR_PRIMARY_CONTAINER;
                badgeText = COLOR_ON_PRIMARY_CONTAINER;
                break;
            case IDLE:
            default:
                accent = COLOR_OUTLINE;
                container = COLOR_SURFACE_HIGH;
                badgeText = COLOR_MUTED;
                break;
        }
        if (!activity.title.contentEquals(liveActivityTitleView.getText())) {
            liveActivityTitleView.setText(activity.title);
        }
        String trace = LiveActivity.traceText(currentLiveTrace);
        String detail = trace.isEmpty() ? activity.detail : activity.detail + "\n最近：" + trace;
        if (!detail.contentEquals(liveActivityDetailView.getText())) {
            liveActivityDetailView.setText(detail);
        }
        if (!activity.badge.contentEquals(liveActivityBadgeView.getText())) {
            liveActivityBadgeView.setText(activity.badge);
        }
        liveActivityBadgeView.setTextColor(badgeText);
        liveActivityBadgeView.setBackground(roundedBackground(container, 999));
        liveActivityCard.setBackground(rippleBackground(COLOR_SURFACE_VARIANT, accent, 16,
                Color.argb(28, 255, 255, 255)));
        String description = "现在正在：" + activity.title + "。" + activity.detail;
        if (!trace.isEmpty()) description += "。最近：" + trace;
        if (!description.contentEquals(liveActivityCard.getContentDescription())) {
            liveActivityCard.setContentDescription(description);
        }
    }

    /** Material 3 首页只显示“现在是否正常”，诊断细节留在维护页。 */
    private void refreshOverview(PassiveKeyService.Status status, PermissionAudit.Result audit,
                                 UpdateManager.Snapshot update) {
        if (heroTitleView == null) return;
        boolean freshSignal = status != null && status.rssi > -127 && status.rssi < 0
                && status.lastSampleAgeMs >= 0L && status.lastSampleAgeMs <= 3000L;
        if (status == null) {
            heroTitleView.setText("正在连接服务");
            renderHeroSignal(false, 0);
            heroZoneView.setText("等待服务绑定");
            heroDetailView.setText("正在启动扫描与通知桥接");
        } else if (!status.serviceEnabled) {
            heroTitleView.setText("无感服务已暂停");
            renderHeroSignal(false, 0);
            heroZoneView.setText("自动解闭锁已关闭");
            heroDetailView.setText("打开下方“自动运行”即可恢复扫描");
        } else if (!status.bluetoothOn) {
            heroTitleView.setText("手机蓝牙未开启");
            renderHeroSignal(false, 0);
            heroZoneView.setText("无法发现车辆");
            heroDetailView.setText("请先打开手机蓝牙，再等待车辆广播");
        } else if (status.geelyConnected) {
            String brandApp = OfficialBrandPolicy.shortAppNameForPackage(status.activeOfficialPkg) + "钥匙";
            heroTitleView.setText(brandApp + "已连接");
            renderHeroSignal(freshSignal, status.rssi);
            heroZoneView.setText(status.zone == null || status.zone.isEmpty()
                    ? "连接态测距中" : displayZone(status.zone));
            heroDetailView.setText(status.gattConnected
                    ? "连接态 RSSI 已挂载 · 自动动作保持运行"
                    : "官方钥匙已连接，正在建立本应用测距通道");
        } else if (status.systemCarConnectedNoNotification) {
            String brandApp = OfficialBrandPolicy.shortAppNameForPackage(status.activeOfficialPkg);
            heroTitleView.setText("蓝牙已连 · 缺少" + brandApp + "常驻通知");
            renderHeroSignal(freshSignal, status.rssi);
            heroZoneView.setText(displayZone(status.zone));
            heroDetailView.setText("请在系统设置开启" + brandApp + "的通知权限与后台保活，或在维护页启用小组件备用");
        } else {
            // 暂停期间两次短探测之间本就不扫描；扫描器重建也会瞬时停扫。
            // 只有真正长时间停扫才显示“恢复”，避免首页标题反复跳。
            heroTitleView.setText(status.scanning || status.wifiPaused
                    ? "正在等待车辆" : "服务正在恢复扫描");
            renderHeroSignal(freshSignal, status.rssi);
            heroZoneView.setText(status.zone == null || status.zone.isEmpty()
                    ? "附近暂无车辆广播" : displayZone(status.zone));
            heroDetailView.setText("自动解锁" + (status.autoUnlock ? "开" : "关")
                    + " · 自动上锁" + (status.autoLock ? "开" : "关")
                    + (status.wiredCharging && status.blockWhenCharging ? " · 插线禁控中" : ""));
        }

        refreshBackgroundHealth(status);
        if (scan3mTitleView != null && scan3mSummaryView != null) {
            if (status == null) {
                scan3mTitleView.setText("最近 3 分钟扫描状态");
                scan3mTitleView.setTextColor(COLOR_TEXT);
                scan3mSummaryView.setText("等待服务绑定，统计最近 3 分钟蓝牙扫描频率…");
            } else {
                String title = status.scan3mTitle == null || status.scan3mTitle.isEmpty()
                        ? "最近 3 分钟扫描状态" : status.scan3mTitle;
                scan3mTitleView.setText(title);
                scan3mTitleView.setTextColor(status.scan3mWarning ? COLOR_AMBER : COLOR_TEXT);
                scan3mSummaryView.setText(status.scan3mSummary == null || status.scan3mSummary.isEmpty()
                        ? "正在采集最近 3 分钟扫描频率…" : status.scan3mSummary);
            }
        }
        refreshBrandAndGarageUi(status);
        if (status != null && status.identityLearned) {
            overviewVehicleTitleView.setText(status.vehicleName == null || status.vehicleName.isEmpty()
                    ? "本车已识别" : status.vehicleName);
            boolean observed = !VehicleLearningState.UNKNOWN.equals(status.learningSource)
                    && !VehicleLearningState.LEGACY.equals(status.learningSource)
                    && !VehicleLearningState.MANUAL.equals(status.learningSource);
            String brandTxt = OfficialBrandPolicy.shortLabel(status.activeBrand);
            overviewVehicleDetailView.setText((observed ? "已学习蓝牙身份" : "已有本车配置")
                    + " · 品牌：" + brandTxt);
            overviewVehicleMetaView.setText(String.format(Locale.ROOT,
                    "连接 ≥ %.0f · 解锁 ≥ %.0f · 上锁 ≤ %.0f dBm / %.1fs · %s",
                    status.connectDbm, status.unlockDbm, status.lockDbm, status.lockDwellMs / 1000f,
                    status.usingDefaultThresholds ? "项目默认" : "自定义"));
        } else {
            overviewVehicleTitleView.setText("尚未识别车辆");
            overviewVehicleDetailView.setText("选择品牌或添加车型后，让官方 App 连接一次即可自动入库");
            overviewVehicleMetaView.setText(status == null ? "等待服务启动" : status.learningMessage);
        }

        if (audit.essentialReady()) {
            overviewHealthTitleView.setText("系统就绪");
            overviewHealthDetailView.setText(audit.summaryLine() + " · 点击查看全检详情");
        } else {
            overviewHealthTitleView.setText(audit.headline());
            overviewHealthDetailView.setText(audit.summaryLine() + " · 点击逐项处理");
        }
        refreshOnboardingBanner(status, audit);

        String chip;
        int chipText;
        int chipBackground;
        if (!audit.essentialReady()) {
            chip = "需要处理";
            chipText = COLOR_RED;
            chipBackground = COLOR_RED_CONTAINER;
        } else if (status == null) {
            chip = "连接中";
            chipText = COLOR_ON_PRIMARY_CONTAINER;
            chipBackground = COLOR_PRIMARY_CONTAINER;
        } else if (!status.serviceEnabled) {
            chip = "已暂停";
            chipText = COLOR_AMBER;
            chipBackground = COLOR_AMBER_CONTAINER;
        } else if (!status.bluetoothOn) {
            chip = "蓝牙关闭";
            chipText = COLOR_AMBER;
            chipBackground = COLOR_AMBER_CONTAINER;
        } else if (status.geelyConnected) {
            chip = "钥匙已连接";
            chipText = COLOR_GREEN;
            chipBackground = COLOR_GREEN_CONTAINER;
        } else {
            chip = "自动运行";
            chipText = COLOR_ON_PRIMARY_CONTAINER;
            chipBackground = COLOR_PRIMARY_CONTAINER;
        }
        topStatusChip.setText(chip);
        topStatusChip.setTextColor(chipText);
        topStatusChip.setBackground(roundedBackground(chipBackground, 999));

        if (maintenanceBadge != null) {
            if (!audit.essentialReady()) {
                maintenanceBadge.setBackground(roundedBackground(COLOR_RED, 999));
                maintenanceBadge.setVisibility(View.VISIBLE);
            } else if (update.updateReady) {
                maintenanceBadge.setBackground(roundedBackground(COLOR_PRIMARY, 999));
                maintenanceBadge.setVisibility(View.VISIBLE);
            } else {
                maintenanceBadge.setVisibility(View.GONE);
            }
        }
    }

    /** 首页只展示系统冻结/调度停滞证据，用户主动暂停或杀后台不会进入异常卡。 */
    private void refreshBackgroundHealth(PassiveKeyService.Status status) {
        if (overviewServiceAnomalyCard == null || overviewServiceAnomalyTitleView == null
                || overviewServiceAnomalyDetailView == null) return;
        BackgroundHealthPolicy.Snapshot health = service == null ? null : service.getBackgroundHealth();
        if (health == null || !health.isAnomaly()
                || (status != null && !status.serviceEnabled)
                || !new VehicleIdentityStore(this).isServiceEnabled()) {
            overviewServiceAnomalyCard.setVisibility(View.GONE);
            return;
        }
        overviewServiceAnomalyTitleView.setText(health.title);
        overviewServiceAnomalyDetailView.setText(health.detail
                + "\n点击查看保活设置与处理建议");
        overviewServiceAnomalyCard.setContentDescription("后台服务异常。" + health.detail
                + "。点击查看保活设置与处理建议");
        overviewServiceAnomalyCard.setVisibility(View.VISIBLE);
    }

    /** 首页直接读取持久化历史，服务暂未绑定时也能显示上一次运行留下的首包与最近三条记录。 */
    private void refreshRecentControlHistory(PassiveKeyService.Status status) {
        if (latestUnlockTelemetryView != null) {
            long liveFirstWallMs = status != null ? status.firstPacketWallMs : 0L;
            int liveFirstRssi = status != null ? status.firstPacketRssi : -127;
            String telemetryText = controlHistoryStore == null
                    ? "本次首包发现：暂无记录\n本次解锁：暂无记录"
                    : controlHistoryStore.latestUnlockTelemetryText(liveFirstWallMs, liveFirstRssi);
            if (!telemetryText.contentEquals(latestUnlockTelemetryView.getText())) {
                latestUnlockTelemetryView.setText(telemetryText);
            }
        }
        if (recentControlsView == null) return;
        String text = controlHistoryStore == null
                ? "暂无解闭锁记录" : controlHistoryStore.displayText();
        if (!text.contentEquals(recentControlsView.getText())) {
            recentControlsView.setText(text);
            DiagnosticLog.detail("UI", "RECENT_CONTROLS_RENDERED",
                    "text=" + text.replace('\n', '|'));
        }
        String description = "最近三次解闭锁时间。" + text.replace('\n', '。')
                + "。仅表示指令已交付官方端，不代表车辆执行回执。";
        CharSequence currentDescription = recentControlsView.getContentDescription();
        if (currentDescription == null || !description.contentEquals(currentDescription)) {
            recentControlsView.setContentDescription(description);
        }
    }

    private void renderHeroSignal(boolean fresh, int rssi) {
        if (fresh) {
            heroSignalView.setText(String.valueOf(rssi));
            heroSignalView.setTextSize(42);
            heroSignalUnitView.setVisibility(View.VISIBLE);
        } else {
            heroSignalView.setText("无信号");
            heroSignalView.setTextSize(18);
            heroSignalUnitView.setVisibility(View.GONE);
        }
    }

    private String displayZone(String zone) {
        if (zone == null) return "";
        return zone.replace(" (无信号)", "").replace("（无信号）", "").trim();
    }

    /** 有已校验更新时优先安装，否则立即发起一次手动检查。 */
    private void handleUpdateAction() {
        UpdateManager.Snapshot update = UpdateManager.snapshot(this);
        if (update.updateReady) {
            promptInstallUpdate();
            return;
        }
        if (update.checking || update.downloading) {
            Toast.makeText(this, "更新任务正在进行，请稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        if (UpdateManager.checkNow(this, true)) {
            Toast.makeText(this, "正在检查 Cloudflare 更新服务…", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, UpdateManager.snapshot(this).status, Toast.LENGTH_LONG).show();
        }
        refreshUi();
    }

    /** 通知点击和手动按钮都先确认一次，避免后台任务直接弹出安装器。 */
    private void promptInstallUpdate() {
        UpdateManager.Snapshot update = UpdateManager.snapshot(this);
        if (!update.updateReady) {
            Toast.makeText(this, "当前没有已下载的更新包", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("安装 v" + update.downloadedVersionName)
                .setMessage("新版本 APK 已通过 SHA-256、包名、构建号和签名校验。\n\n"
                        + "下一步会打开 Android 系统安装器；覆盖安装不会清除现有车辆配置和授权。")
                .setNegativeButton("稍后", null)
                .setPositiveButton("开始安装", (dialog, which) -> openUpdateInstaller())
                .show();
    }

    private void maybeAutoLaunchFirstConnectGuide() {
        if (checkedAutoOnboarding || isFinishing()) return;
        checkedAutoOnboarding = true;
        Intent intent = getIntent();
        if (intent != null && intent.getBooleanExtra(UpdateManager.EXTRA_OPEN_UPDATE, false)) return;
        VehicleIdentityStore store = new VehicleIdentityStore(this);
        VehicleGarage garage = store.loadGarage();
        boolean anyLearned = false;
        for (VehicleProfile profile : garage.profiles) {
            if (profile.hasLearnedAddress()) {
                anyLearned = true;
                break;
            }
        }
        if (FirstConnectFlow.shouldAutoLaunch(
                store.isOnboardingCompleted(), store.isOnboardingDismissed(), anyLearned)) {
            startActivity(new Intent(this, FirstConnectGuideActivity.class));
        }
    }

    private void refreshOnboardingBanner(PassiveKeyService.Status status, PermissionAudit.Result audit) {
        if (overviewOnboardingCard == null) return;
        VehicleIdentityStore store = new VehicleIdentityStore(this);
        VehicleGarage garage = store.loadGarage();
        boolean anyLearned = false;
        for (VehicleProfile profile : garage.profiles) {
            if (profile.hasLearnedAddress()) {
                anyLearned = true;
                break;
            }
        }
        FirstConnectFlow.Input input = new FirstConnectFlow.Input();
        input.hasGarageProfile = !garage.profiles.isEmpty();
        input.hasLearnedAddress = status != null && status.identityLearned;
        input.anyGarageLearnedAddress = anyLearned;
        input.permissionsReady = audit != null && audit.essentialReady();
        input.officialAppInstalled = OfficialTarget.isAnyInstalled(this);
        input.signalFresh = status != null && status.rssi > -127 && status.rssi < 0
                && status.lastSampleAgeMs >= 0L && status.lastSampleAgeMs <= 4000L;
        input.officialConnected = status != null && status.geelyConnected;
        input.systemCarConnectedNoNotification = status != null && status.systemCarConnectedNoNotification;
        input.onboardingCompleted = store.isOnboardingCompleted();
        input.onboardingDismissed = store.isOnboardingDismissed();

        FirstConnectFlow.State state = FirstConnectFlow.evaluate(input);
        if (!state.shouldShowResumeBanner) {
            overviewOnboardingCard.setVisibility(View.GONE);
            return;
        }
        overviewOnboardingCard.setVisibility(View.VISIBLE);
        overviewOnboardingTitleView.setText("首次连接引导 · 第 " + state.step.number + "/4 步："
                + state.step.title);
        String detail;
        if (state.step == FirstConnectFlow.Step.SELECT_VEHICLE) {
            detail = "点击先选定车辆品牌与型号";
        } else if (state.step == FirstConnectFlow.Step.PERMISSIONS) {
            detail = "还差必要系统权限或蓝牙开关，点击继续配置";
        } else {
            detail = "走近爱车并用官方 App 连一次即可自动完成绑定，点击查看进度";
        }
        overviewOnboardingDetailView.setText(detail);
    }

    private TextView brandPillButton(String label, Runnable onClick) {
        TextView btn = text(label, 12, COLOR_TEXT, Typeface.BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setClickable(true);
        btn.setFocusable(true);
        btn.setOnClickListener(v -> onClick.run());
        return btn;
    }

    private void selectGlobalBrandMode(OfficialBrandPolicy.Brand mode) {
        VehicleIdentityStore store = new VehicleIdentityStore(this);
        store.setBrandMode(mode);
        if (service != null) {
            service.reloadGarageConfiguration(true);
        } else {
            KeyNotificationBridgeService.setFilterBrand(this, mode);
        }
        lastGarageRenderSignature = "";
        Toast.makeText(this, "已切换为：" + OfficialBrandPolicy.displayNameForBrand(mode),
                Toast.LENGTH_SHORT).show();
        refreshUi();
    }

    private void switchToMultiCarAutoMode() {
        VehicleIdentityStore store = new VehicleIdentityStore(this);
        store.setPinnedProfileId("");
        if (service != null) {
            service.reloadGarageConfiguration(true);
        }
        lastGarageRenderSignature = "";
        Toast.makeText(this, "已切换为多车自动无感模式", Toast.LENGTH_SHORT).show();
        refreshUi();
    }

    private void refreshBrandAndGarageUi(PassiveKeyService.Status status) {
        VehicleIdentityStore store = new VehicleIdentityStore(this);
        VehicleGarage garage = store.loadGarage();
        boolean consumerInstalled = OfficialTarget.isConsumerInstalled(this);
        boolean galaxyInstalled = OfficialTarget.isGalaxyInstalled(this);
        boolean lynkcoInstalled = OfficialTarget.isLynkcoInstalled(this);
        boolean geometryInstalled = OfficialTarget.isGeometryInstalled(this);
        OfficialBrandPolicy.Brand activeBrand = status != null
                ? status.activeBrand : OfficialTarget.resolveBrand(this, garage.brandMode, OfficialBrandPolicy.Brand.AUTO);
        if (heroOfficialClientBadgeView != null) {
            heroOfficialClientBadgeView.setText(OfficialBrandPolicy.shortLabel(activeBrand));
        }
        if (manualChannelHintView != null) {
            manualChannelHintView.setText("当前控制端："
                    + OfficialBrandPolicy.displayNameForBrand(activeBrand) + "（需蓝牙钥匙已连接）");
        }
        if (officialClientsDetailView != null) {
            officialClientsDetailView.setText(
                    "吉利汽车 App（com.geely.consumer）：" + (consumerInstalled ? "已安装" : "未安装") + "\n"
                            + "银河 App（com.geelygalaxy.customer）：" + (galaxyInstalled ? "已安装" : "未安装") + "\n"
                            + "领克 App（com.lynkco.customer）：" + (lynkcoInstalled ? "已安装" : "未安装") + "\n"
                            + "吉利几何 App（com.geely.newenergy）：" + (geometryInstalled ? "已安装" : "未安装") + "\n"
                            + "当前选择模式：" + OfficialBrandPolicy.displayNameForBrand(garage.brandMode) + "\n"
                            + "当前车库：" + garage.profiles.size() + " 台档案（"
                            + garage.enabledCount() + " 台参与自动无感）"
            );
        }
        styleBrandPill(brandModeAutoBtn, garage.brandMode == OfficialBrandPolicy.Brand.AUTO);
        styleBrandPill(brandModeConsumerBtn, garage.brandMode == OfficialBrandPolicy.Brand.CONSUMER);
        styleBrandPill(brandModeGalaxyBtn, garage.brandMode == OfficialBrandPolicy.Brand.GALAXY);
        styleBrandPill(brandModeLynkcoBtn, garage.brandMode == OfficialBrandPolicy.Brand.LYNKCO);
        styleBrandPill(brandModeGeometryBtn, garage.brandMode == OfficialBrandPolicy.Brand.GEOMETRY);

        if (garageModeSummaryView != null) {
            if (!garage.learningProfileId.isEmpty()) {
                garageModeSummaryView.setText("学习新车中");
            } else if (!garage.pinnedProfileId.isEmpty()) {
                garageModeSummaryView.setText("已锁定单车");
            } else if (garage.enabledCount() >= 2) {
                garageModeSummaryView.setText("多车自动(" + garage.enabledCount() + "台)");
            } else if (garage.enabledCount() == 1) {
                garageModeSummaryView.setText("单车启用");
            } else {
                garageModeSummaryView.setText("待添加车辆");
            }
        }
        if (garageMultiAutoButton != null) {
            boolean showMulti = !garage.pinnedProfileId.isEmpty() || !garage.learningProfileId.isEmpty();
            garageMultiAutoButton.setVisibility(showMulti ? View.VISIBLE : View.GONE);
        }
        if (garageListContainer == null) return;
        StringBuilder sig = new StringBuilder();
        sig.append(garage.brandMode).append('|').append(garage.pinnedProfileId)
                .append('|').append(garage.learningProfileId).append('|')
                .append(status != null ? status.activeProfileId : "").append('|')
                .append(status != null && status.geelyConnected);
        for (VehicleProfile p : garage.profiles) {
            sig.append(';').append(p.id).append(':').append(p.displayTitle())
                    .append(':').append(p.alias).append(':').append(p.modelHint)
                    .append(':').append(p.brand).append(':').append(p.enabled)
                    .append(':').append(p.hasLearnedAddress())
                    .append(':').append(p.identity != null ? p.identity.address : "")
                    .append(':').append(p.identity != null ? p.identity.name : "")
                    .append(':').append(p.identity != null ? p.identity.vinTail3 : "");
        }
        String nextSig = sig.toString();
        if (nextSig.equals(lastGarageRenderSignature)) return;
        lastGarageRenderSignature = nextSig;
        garageListContainer.removeAllViews();
        if (garage.profiles.isEmpty()) {
            TextView empty = text("车库暂无档案：点击下方“+ 添加车型 / 新车”选择吉利、银河、领克或几何车型。",
                    12, COLOR_MUTED, Typeface.NORMAL);
            empty.setPadding(dp(4), dp(6), dp(4), dp(2));
            garageListContainer.addView(empty);
            return;
        }
        for (VehicleProfile profile : garage.profiles) {
            garageListContainer.addView(buildGarageRow(profile, garage, status));
        }
    }

    private void styleBrandPill(TextView btn, boolean selected) {
        if (btn == null) return;
        btn.setTextColor(selected ? COLOR_ON_PRIMARY_CONTAINER : COLOR_MUTED);
        btn.setBackground(roundedBackground(
                selected ? COLOR_PRIMARY_CONTAINER : COLOR_SURFACE_VARIANT, 12));
    }

    private View buildGarageRow(VehicleProfile profile, VehicleGarage garage,
                                PassiveKeyService.Status status) {
        boolean isPinned = profile.id.equals(garage.pinnedProfileId);
        boolean isLearning = profile.id.equals(garage.learningProfileId);
        boolean isSessionActive = status != null && profile.id.equals(status.activeProfileId);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        row.setClickable(true);
        row.setFocusable(true);
        int border = isPinned || isSessionActive ? COLOR_PRIMARY : COLOR_OUTLINE;
        row.setBackground(rippleBackground(COLOR_SURFACE_VARIANT, border, 14,
                Color.argb(28, 255, 255, 255)));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        String titleStr = profile.displayTitle();
        TextView title = text(titleStr, 14, profile.enabled ? COLOR_TEXT : COLOR_MUTED, Typeface.BOLD);
        left.addView(title);

        String stateTag = isLearning ? "等待连接学习"
                : isPinned ? "当前唯一锁定"
                : !profile.enabled ? "已停用"
                : profile.hasLearnedAddress() ? "已绑定 · 自动无感"
                : (profile.hasMatchableClue() ? "已填尾号 · 待连接" : "待连接学习");
        StringBuilder detail = new StringBuilder();
        detail.append(OfficialBrandPolicy.shortLabel(profile.brand)).append(" · ").append(stateTag);
        if (profile.identity != null) {
            if (!profile.identity.name.isEmpty() && !profile.identity.name.equals(titleStr)) {
                detail.append(" · ").append(profile.identity.name);
            } else if (!profile.identity.vinTail3.isEmpty()) {
                detail.append(" · 尾号").append(profile.identity.vinTail3);
            } else if (!profile.identity.vinTail2.isEmpty()) {
                detail.append(" · 尾号").append(profile.identity.vinTail2);
            }
            if (profile.hasLearnedAddress() && profile.identity.address.length() >= 5) {
                detail.append(" (…")
                        .append(profile.identity.address.substring(profile.identity.address.length() - 5))
                        .append(")");
            }
        }
        TextView sub = text(detail.toString(), 11, COLOR_MUTED, Typeface.NORMAL);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(2);
        left.addView(sub, subLp);
        top.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        String badgeText = isSessionActive && status != null && status.geelyConnected ? "已连接"
                : (isPinned ? "锁定" : (profile.enabled ? "启用" : "停用"));
        int badgeFg = profile.enabled ? COLOR_ON_PRIMARY_CONTAINER : COLOR_MUTED;
        int badgeBg = profile.enabled ? COLOR_PRIMARY_CONTAINER : COLOR_SURFACE_HIGH;
        TextView badge = text(badgeText, 11, badgeFg, Typeface.BOLD);
        badge.setPadding(dp(8), dp(4), dp(8), dp(4));
        badge.setBackground(roundedBackground(badgeBg, 999));
        top.addView(badge);
        row.addView(top, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout ops = new LinearLayout(this);
        ops.setOrientation(LinearLayout.HORIZONTAL);
        ops.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams opsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        opsLp.topMargin = dp(8);

        TextView moreBtn = text("切换 / 锁定", 11, COLOR_MUTED, Typeface.BOLD);
        moreBtn.setPadding(dp(10), dp(5), dp(10), dp(5));
        moreBtn.setBackground(roundedBackground(COLOR_SURFACE_HIGH, 999));
        moreBtn.setClickable(true);
        moreBtn.setFocusable(true);
        moreBtn.setOnClickListener(v -> showVehicleProfileActions(profile, garage));

        TextView aliasBtn = text("设别名", 11, COLOR_ON_PRIMARY_CONTAINER, Typeface.BOLD);
        aliasBtn.setPadding(dp(10), dp(5), dp(10), dp(5));
        aliasBtn.setBackground(roundedBackground(COLOR_PRIMARY_CONTAINER, 999));
        aliasBtn.setClickable(true);
        aliasBtn.setFocusable(true);
        aliasBtn.setOnClickListener(v -> promptAddOrEditVehicle(profile));

        TextView deleteBtn = text("删除", 11, COLOR_RED, Typeface.BOLD);
        deleteBtn.setPadding(dp(10), dp(5), dp(10), dp(5));
        deleteBtn.setBackground(roundedBackground(COLOR_RED_CONTAINER, 999));
        deleteBtn.setClickable(true);
        deleteBtn.setFocusable(true);
        deleteBtn.setOnClickListener(v -> confirmDeleteVehicleProfile(profile));

        LinearLayout.LayoutParams b1Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        b1Lp.rightMargin = dp(6);
        LinearLayout.LayoutParams b2Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        b2Lp.rightMargin = dp(6);
        ops.addView(moreBtn, b1Lp);
        ops.addView(aliasBtn, b2Lp);
        ops.addView(deleteBtn);
        row.addView(ops, opsLp);

        row.setOnClickListener(v -> showVehicleProfileActions(profile, garage));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        row.setLayoutParams(lp);
        return row;
    }

    private void confirmDeleteVehicleProfile(VehicleProfile profile) {
        if (profile == null) return;
        new AlertDialog.Builder(this)
                .setTitle("删除绑定车辆")
                .setMessage("确认从车库删除「" + profile.displayTitle() + "」？删除后将不再自动匹配该车辆。")
                .setNegativeButton("取消", null)
                .setPositiveButton("确认删除", (dialog, which) -> {
                    VehicleIdentityStore store = new VehicleIdentityStore(this);
                    store.removeProfile(profile.id);
                    if (service != null) service.reloadGarageConfiguration(true);
                    lastGarageRenderSignature = "";
                    Toast.makeText(this, "已删除车辆：" + profile.displayTitle(), Toast.LENGTH_SHORT).show();
                    refreshUi();
                })
                .show();
    }

    private void showVehicleProfileActions(VehicleProfile profile, VehicleGarage garage) {
        boolean isPinned = profile.id.equals(garage.pinnedProfileId);
        java.util.List<String> labels = new java.util.ArrayList<>();
        java.util.List<Runnable> actions = new java.util.ArrayList<>();

        if (isPinned) {
            labels.add("取消单车锁定（恢复多车自动）");
            actions.add(this::switchToMultiCarAutoMode);
        } else {
            labels.add("仅限此车（锁定该车辆与品牌）");
            actions.add(() -> {
                VehicleIdentityStore store = new VehicleIdentityStore(this);
                if (!profile.enabled) {
                    store.upsertProfile(profile.withEnabled(true), true, false);
                } else {
                    store.setPinnedProfileId(profile.id);
                }
                if (service != null) service.reloadGarageConfiguration(true);
                lastGarageRenderSignature = "";
                refreshUi();
            });
        }
        labels.add(profile.enabled ? "暂停此车（不参与自动无感）" : "启用此车（参与自动无感）");
        actions.add(() -> {
            VehicleIdentityStore store = new VehicleIdentityStore(this);
            store.upsertProfile(profile.withEnabled(!profile.enabled), false, false);
            if (service != null) service.reloadGarageConfiguration(true);
            lastGarageRenderSignature = "";
            refreshUi();
        });
        labels.add("编辑车型、别名与品牌");
        actions.add(() -> promptAddOrEditVehicle(profile));
        labels.add("设为待学习新车（清空旧地址重新连接）");
        actions.add(() -> {
            VehicleIdentityStore store = new VehicleIdentityStore(this);
            VehicleProfile cleared = profile.withIdentity(null, VehicleLearningState.UNKNOWN);
            store.upsertProfile(cleared, false, true);
            if (service != null) service.startLearningProfile(profile.id);
            lastGarageRenderSignature = "";
            Toast.makeText(this, "请靠近车辆并让官方 App 连接一次以完成学习", Toast.LENGTH_LONG).show();
            refreshUi();
        });
        labels.add("从车库删除此车");
        actions.add(() -> confirmDeleteVehicleProfile(profile));

        new AlertDialog.Builder(this)
                .setTitle(profile.displayTitle() + " · " + OfficialBrandPolicy.shortLabel(profile.brand))
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .setNegativeButton("关闭", null)
                .show();
    }

    /** 新增或编辑车辆对话框：提供品牌、常见车型预设、自定义别名与可选 VIN 尾号。 */
    private void promptAddOrEditVehicle(VehicleProfile existing) {
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        content.setPadding(pad, dp(8), pad, dp(8));

        final OfficialBrandPolicy.Brand[] selectedBrand = new OfficialBrandPolicy.Brand[]{
                existing != null ? existing.brand : new VehicleIdentityStore(this).getBrandMode()
        };
        content.addView(text("1. 选择官方品牌", 13, COLOR_TEXT, Typeface.BOLD));
        LinearLayout brandRow1 = new LinearLayout(this);
        brandRow1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams br1Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        br1Lp.topMargin = dp(8);
        LinearLayout brandRow2 = new LinearLayout(this);
        brandRow2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams br2Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        br2Lp.topMargin = dp(6);
        final TextView[] brandBtns = new TextView[5];
        OfficialBrandPolicy.Brand[] brandChoices = new OfficialBrandPolicy.Brand[]{
                OfficialBrandPolicy.Brand.CONSUMER,
                OfficialBrandPolicy.Brand.GALAXY,
                OfficialBrandPolicy.Brand.LYNKCO,
                OfficialBrandPolicy.Brand.GEOMETRY,
                OfficialBrandPolicy.Brand.AUTO
        };
        String[] brandTitles = new String[]{"吉利汽车", "吉利银河", "领克", "吉利几何", "自动识别"};
        final Runnable refreshBrandBtns = () -> {
            for (int i = 0; i < brandChoices.length; i++) {
                boolean active = selectedBrand[0] == brandChoices[i];
                styleBrandPill(brandBtns[i], active);
            }
        };
        for (int i = 0; i < brandChoices.length; i++) {
            final OfficialBrandPolicy.Brand b = brandChoices[i];
            brandBtns[i] = brandPillButton(brandTitles[i], () -> {
                selectedBrand[0] = b;
                refreshBrandBtns.run();
            });
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(0, dp(36), 1f);
            if (i < 3) {
                if (i < 2) pLp.rightMargin = dp(6);
                brandRow1.addView(brandBtns[i], pLp);
            } else {
                if (i == 3) pLp.rightMargin = dp(6);
                brandRow2.addView(brandBtns[i], pLp);
            }
        }
        refreshBrandBtns.run();
        content.addView(brandRow1, br1Lp);
        content.addView(brandRow2, br2Lp);

        content.addView(text("2. 快捷选择车型（点击自动填充品牌与名称）", 13, COLOR_TEXT, Typeface.BOLD), supportLp());
        EditText aliasInput = new EditText(this);
        aliasInput.setHint("车辆名称，例如：星越L / 家里的银河E5");
        aliasInput.setSingleLine(true);
        aliasInput.setTextColor(COLOR_TEXT);
        aliasInput.setHintTextColor(COLOR_MUTED);
        if (existing != null) {
            aliasInput.setText(existing.alias.isEmpty() ? existing.modelHint : existing.alias);
        }

        final String[] selectedModelHint = new String[]{existing != null ? existing.modelHint : ""};
        android.widget.HorizontalScrollView chipScroll = new android.widget.HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        for (OfficialBrandPolicy.ModelPreset preset : OfficialBrandPolicy.PRESETS) {
            TextView chip = text(preset.modelName, 12, COLOR_ON_PRIMARY_CONTAINER, Typeface.BOLD);
            chip.setPadding(dp(12), dp(7), dp(12), dp(7));
            chip.setBackground(roundedBackground(COLOR_SURFACE_VARIANT, 999));
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setOnClickListener(v -> {
                selectedBrand[0] = preset.brand;
                selectedModelHint[0] = preset.modelName;
                aliasInput.setText(preset.modelName);
                refreshBrandBtns.run();
            });
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cLp.rightMargin = dp(8);
            chipRow.addView(chip, cLp);
        }
        chipScroll.addView(chipRow);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        scLp.topMargin = dp(8);
        content.addView(chipScroll, scLp);

        content.addView(text("3. 自定义车辆别名（方便区分多车）", 13, COLOR_TEXT, Typeface.BOLD), supportLp());
        LinearLayout.LayoutParams aliasLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        aliasLp.topMargin = dp(4);
        content.addView(aliasInput, aliasLp);

        EditText vinInput = new EditText(this);
        vinInput.setHint("可选：车架号后 2~3 位（如 245），留空则连车自动学");
        vinInput.setSingleLine(true);
        vinInput.setTextColor(COLOR_TEXT);
        vinInput.setHintTextColor(COLOR_MUTED);
        if (existing != null && existing.identity != null) {
            String suffix = !existing.identity.vinTail3.isEmpty()
                    ? existing.identity.vinTail3 : existing.identity.vinTail2;
            vinInput.setText(suffix);
        }
        content.addView(text("4. VIN 尾号匹配（可选）", 13, COLOR_TEXT, Typeface.BOLD), supportLp());
        content.addView(vinInput, aliasLp);

        scroll.addView(content);
        new AlertDialog.Builder(this)
                .setTitle(existing == null ? "添加车型 / 新车" : "编辑车辆档案")
                .setView(scroll)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (dialog, which) -> {
                    String alias = aliasInput.getText() == null ? "" : aliasInput.getText().toString().trim();
                    String rawVin = vinInput.getText() == null ? "" : vinInput.getText().toString().trim();
                    String digits = rawVin.replaceAll("[^0-9A-Za-z]", "").toUpperCase(Locale.ROOT);
                    if (digits.length() > 3) digits = digits.substring(digits.length() - 3);
                    VehicleIdentity nextIdentity = existing != null ? existing.identity : null;
                    String nextSource = existing != null ? existing.learningSource : VehicleLearningState.UNKNOWN;
                    boolean startLearn = false;
                    if (digits.length() >= 2) {
                        String tail3 = digits.length() == 3 ? digits : "";
                        String tail2 = digits.substring(digits.length() - 2);
                        String name = !tail3.isEmpty() ? ("GeelyVehicle" + tail3) : "";
                        boolean same = nextIdentity != null && (!tail3.isEmpty()
                                ? tail3.equalsIgnoreCase(nextIdentity.vinTail3)
                                : tail2.equalsIgnoreCase(nextIdentity.vinTail2));
                        if (!same) {
                            nextIdentity = new VehicleIdentity("", name, tail2, tail3, "", -1, System.currentTimeMillis());
                            nextSource = VehicleLearningState.MANUAL;
                        }
                    } else if (existing == null) {
                        nextIdentity = null;
                        startLearn = true;
                    }
                    VehicleIdentityStore store = new VehicleIdentityStore(this);
                    String id = existing != null ? existing.id : store.nextProfileId();
                    VehicleProfile saved = new VehicleProfile(id, alias, selectedBrand[0],
                            selectedModelHint[0], nextIdentity, nextSource,
                            existing == null || existing.enabled);
                    store.upsertProfile(saved, false, startLearn);
                    if (service != null) {
                        if (startLearn) service.startLearningProfile(id);
                        else service.reloadGarageConfiguration(true);
                    }
                    lastGarageRenderSignature = "";
                    Toast.makeText(this, startLearn
                            ? "已添加车辆，请连接一次官方蓝牙钥匙完成学习"
                            : "已保存车辆档案：" + saved.displayTitle(), Toast.LENGTH_LONG).show();
                    refreshUi();
                })
                .show();
    }

    private void openUpdateInstaller() {
        if (!UpdateManager.canInstallPackages(this)) {
            pendingInstallAfterPermission = true;
            new AlertDialog.Builder(this)
                    .setTitle("需要安装未知应用权限")
                    .setMessage("Android 要求由你允许本应用打开系统安装器。授权后返回本页会继续安装。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("去授权", (dialog, which) -> {
                        try {
                            startActivity(UpdateManager.installPermissionIntent(this));
                        } catch (Throwable unavailable) {
                            Toast.makeText(this, "无法打开安装权限设置，正在打开应用详情",
                                    Toast.LENGTH_LONG).show();
                            openAppDetails();
                        }
                    })
                    .show();
            return;
        }
        if (!UpdateManager.openInstaller(this)) {
            Toast.makeText(this, "无法打开系统安装器，请确认下载文件仍然存在", Toast.LENGTH_LONG).show();
        }
        refreshUi();
    }

    /** 更新通知带一次性标记；打开后立即消费，防止每次onResume重复弹窗。 */
    private void handleUpdateIntent(Intent intent) {
        if (intent == null || !intent.getBooleanExtra(UpdateManager.EXTRA_OPEN_UPDATE, false)) return;
        intent.removeExtra(UpdateManager.EXTRA_OPEN_UPDATE);
        setIntent(intent);
        setTab(TAB_MAINTENANCE);
        handler.postDelayed(() -> {
            if (UpdateManager.hasDownloadedUpdate(this)) promptInstallUpdate();
            else Toast.makeText(this, "更新包已不存在，请重新检查更新", Toast.LENGTH_LONG).show();
        }, 200L);
    }

    /** 主页只显示结论和最需要处理的几项，完整逐项状态在授权引导页。 */
    private String permissionCardText(PermissionAudit.Result audit) {
        StringBuilder text = new StringBuilder(audit.headline())
                .append("\n").append(audit.summaryLine())
                .append("\n").append(audit.background.shortLine);
        int shown = 0;
        for (PermissionAudit.Row row : audit.rows) {
            if (row.isReady() || shown >= 3) continue;
            text.append("\n• ").append(row.item.title).append("：");
            if (row.item == PermissionAudit.Item.LISTENER && row.isWaiting()) {
                text.append("授权仍在，系统正在重连");
            } else {
                text.append(row.statusLabel());
            }
            shown++;
        }
        return text.toString();
    }

    /** 每次界面刷新采样运行态原始/平滑RSSI；失效时绘制断点，阈值随用户配置实时更新。 */
    private void updateRssiChart(PassiveKeyService.Status status) {
        if (rssiChartView == null || rssiChartSummaryView == null) return;
        long now = android.os.SystemClock.elapsedRealtime();
        float unlock = status != null ? status.unlockDbm : new VehicleIdentityStore(this).getUnlockDbm();
        float lock = status != null ? status.lockDbm : new VehicleIdentityStore(this).getLockDbm();
        float connect = status != null ? status.connectDbm : new VehicleIdentityStore(this).getConnectDbm();
        rssiChartView.setThresholds(unlock, lock, connect);
        boolean fresh = status != null && status.rssi > -105 && status.rssi < 0
                && status.lastSampleAgeMs >= 0L && status.lastSampleAgeMs <= 3000L;
        if (fresh) {
            rssiChartView.addSample(now, status.rssi, status.smoothRssi);
            String smooth = Float.isFinite(status.smoothRssi)
                    ? String.format(Locale.ROOT, "%.1f", status.smoothRssi) : "--";
            rssiChartSummaryView.setText(String.format(Locale.ROOT,
                    "当前：原始%d dBm · 平滑%s dBm · %s\n%s · 来源：%s · 样本年龄%dms",
                    status.rssi, smooth, status.zone, rssiChartView.summary(now),
                    status.source == null || status.source.isEmpty() ? "未知" : status.source,
                    status.lastSampleAgeMs)
                    + (status.advertisingCadence == null || status.advertisingCadence.isEmpty()
                    ? "" : "\n" + status.advertisingCadence));
        } else {
            rssiChartView.addGap(now);
            rssiChartSummaryView.setText("当前无新鲜RSSI信号 · " + rssiChartView.summary(now)
                    + (status == null ? "\n等待服务绑定"
                    : "\n" + status.zone + (status.advertisingCadence == null
                    || status.advertisingCadence.isEmpty() ? "" : "\n" + status.advertisingCadence)));
        }
    }

    /** 根据总开关、插线、行驶及防连点状态刷新测试按钮，不主动执行车控。 */
    private void refreshManualControls(PassiveKeyService.Status status) {
        boolean enabled = status != null && status.manualControlEnabled;
        manualUnlockButton.setEnabled(enabled);
        manualLockButton.setEnabled(enabled);
        manualUnlockButton.setAlpha(enabled ? 1f : 0.4f);
        manualLockButton.setAlpha(enabled ? 1f : 0.4f);
        manualControlView.setText(status == null ? "等待服务绑定，暂不能测试" : status.manualControlMessage);
    }

    /** 同时刷新链路阶段、广播节奏、控制器能力和两个实验开关。 */
    private void refreshLatencyUi(PassiveKeyService.Status status) {
        if (unlockTraceView != null) {
            unlockTraceView.setText(status == null ? "等待服务绑定" : status.unlockTrace);
        }
        if (bluetoothCapabilityView != null) {
            if (status == null) {
                bluetoothCapabilityView.setText("等待服务绑定");
            } else {
                bluetoothCapabilityView.setText(status.bluetoothCapabilities
                        + "\n当前匹配：" + status.scanMatchMode
                        + " · GATT优先级：" + status.gattPriority
                        + (status.bluetoothCapabilityAdvice.isEmpty()
                        ? "" : "\n" + status.bluetoothCapabilityAdvice));
            }
        }
        VehicleIdentityStore store = new VehicleIdentityStore(this);
        if (try2mPhySwitch != null) {
            settingSwitches = true;
            try2mPhySwitch.setChecked(status != null
                    ? status.try2mPhy : store.isTry2mPhyEnabled());
            settingSwitches = false;
        }
    }

    /** vivo/OriginOS 的系统测距服务有已知 system_server 崩溃风险，入口保持禁用。 */
    private void refreshRangingAvailability() {
        if (rangingButton == null) return;
        String blocked = BleRangingController.supportSummary(this);
        if (RangingDisplayPolicy.isOemBlocked(Build.MANUFACTURER, Build.BRAND, Build.MODEL)
                || !BleRangingController.isSupported(this)) {
            rangingButton.setEnabled(false);
            rangingButton.setText("实验测距不可用");
            if (rangingDetailView != null && straightRangingInactive()) {
                rangingDetailView.setText(blocked);
            }
        } else if (!rangingController.isActive()) {
            rangingButton.setEnabled(true);
            rangingButton.setText("开始实时测距");
        }
    }

    private boolean straightRangingInactive() {
        return rangingController == null || !rangingController.isActive();
    }

    /** 实时测距只影响界面，不改变无感解锁阈值或车控安全门。 */
    private void toggleRanging() {
        if (rangingController.isActive()) {
            stopRanging("用户停止");
            return;
        }
        String address = service != null ? service.getStatus().vehicleAddress : "";
        if (address == null || address.isEmpty()) {
            VehicleIdentity identity = new VehicleIdentityStore(this).load();
            address = identity == null ? "" : identity.address;
        }
        if (address == null || address.isEmpty()) {
            Toast.makeText(this, "先让官方 App 连接一次车辆，完成本车识别后再测距",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (!BleRangingController.isSupported(this)) {
            String unavailable = BleRangingController.supportSummary(this);
            Toast.makeText(this, unavailable, Toast.LENGTH_LONG).show();
            rangingDetailView.setText(unavailable);
            refreshRangingAvailability();
            return;
        }
        if (!hasRangingPermission()) {
            rangingDetailView.setText("首次测距需授权「附近设备/测距」权限");
            requestPermissions(new String[]{Manifest.permission.RANGING},
                    REQUEST_RANGING_PERMISSION);
            return;
        }
        if (rangingButton != null) rangingButton.setEnabled(false);
        boolean started = rangingController.start(this, address, new BleRangingController.Listener() {
            @Override
            public void onState(boolean active, String message) {
                handler.post(() -> {
                    if (rangingButton != null) {
                        rangingButton.setEnabled(true);
                        rangingButton.setText(active ? "停止实时测距" : "开始实时测距");
                    }
                    if (rangingDetailView != null) rangingDetailView.setText(message);
                    if (!active && rangingBar != null) rangingBar.setProgress(0);
                    if (!active) refreshRangingAvailability();
                });
            }

            @Override
            public void onResult(RangingDisplayPolicy.Input input) {
                handler.post(() -> {
                    if (input == null) return;
                    input.nowMonoMs = android.os.SystemClock.elapsedRealtime();
                    RangingDisplayPolicy.Result result = RangingDisplayPolicy.evaluate(input);
                    if (rangingDistanceView != null) rangingDistanceView.setText(result.distanceText);
                    if (rangingDetailView != null) rangingDetailView.setText(result.detail);
                    if (rangingBar != null) rangingBar.setProgress(result.progress);
                });
            }
        });
        if (!started) {
            refreshRangingAvailability();
        }
    }

    private void stopRanging(String reason) {
        if (rangingController == null) return;
        boolean wasActive = rangingController.isActive();
        rangingController.stop();
        if (!wasActive) return;
        if (rangingButton != null) rangingButton.setText("开始实时测距");
        if (rangingBar != null) rangingBar.setProgress(0);
        if (rangingDetailView != null) rangingDetailView.setText("已停止 · " + reason);
    }

    /** 显式启动/结束临时广播周期测试；该测试不修改任何永久配置。 */
    private void toggleBroadcastPeriodProbe() {
        if (service == null) {
            Toast.makeText(this, "服务尚未绑定，请稍后重试", Toast.LENGTH_LONG).show();
            return;
        }
        String message;
        if (service.isBroadcastPeriodProbeActive()) {
            BroadcastPeriodProbe.Result result = service.finishBroadcastPeriodProbe("user_stopped");
            message = "测试已结束：" + result.verdict;
        } else {
            message = service.startBroadcastPeriodProbe();
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        refreshUi();
    }

    /** 广播周期测试结果独立刷新，保持实时但不把统计写进主状态文本。 */
    /** 伴生设备是用户主动确认的系统关联，不是静默权限；解除后立即撤销后台豁免。 */
    private void manageCompanionAux() {
        if (android.os.Build.VERSION.SDK_INT < 31) {
            Toast.makeText(this, "伴生设备关联需要 Android 12 及以上", Toast.LENGTH_LONG).show();
            return;
        }
        if (!CompanionDeviceSupport.isAssociated(this)) {
            CompanionDeviceSupport.requestAssociation(this);
            handler.postDelayed(() -> {
                CompanionDeviceSupport.refresh(this);
                refreshUi();
            }, 800L);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("系统级辅助已关联")
                .setMessage("已关联车机伴生设备。重新关联可选择另一台车；解除关联会撤销系统后台运行/联网豁免。")
                .setNegativeButton("解除关联", (dialog, which) -> {
                    CompanionDeviceSupport.disassociate(this);
                    refreshUi();
                })
                .setNeutralButton("关闭", null)
                .setPositiveButton("重新关联", (dialog, which) ->
                        CompanionDeviceSupport.requestAssociation(this))
                .show();
    }

    /** 同时显示第二路系统代扫和伴生设备关联状态，不把“已申请”说成“已保证不被杀”。 */
    private void refreshCompanionAuxUi() {
        if (companionAuxStatusView == null || companionAuxButton == null) return;
        StringBuilder value = new StringBuilder();
        if (service == null) {
            value.append("系统代扫：等待服务绑定");
        } else {
            PassiveKeyService.Status status = service.getStatus();
            value.append("系统代扫：").append(status.systemAuxScanActive ? "已启动" : "未启动");
            if (status.lastSystemAuxScanAtWallMs > 0L) {
                value.append(" · 最近广播 ").append(formatWallTime(status.lastSystemAuxScanAtWallMs));
            } else {
                value.append(" · 尚无广播");
            }
        }
        value.append('\n').append(CompanionDeviceSupport.status(this));
        companionAuxStatusView.setText(value.toString());
        companionAuxButton.setText(CompanionDeviceSupport.isAssociated(this)
                ? "管理伴生设备关联" : "关联车机伴生设备");
    }

    private void refreshBroadcastPeriodProbe() {
        if (broadcastPeriodStatusView == null || broadcastPeriodButton == null) return;
        if (service == null) {
            broadcastPeriodStatusView.setText("尚未测试\n服务绑定后可测试本车广播周期");
            broadcastPeriodButton.setText("测试本车广播周期 20 秒");
            broadcastPeriodButton.setEnabled(false);
            return;
        }
        BroadcastPeriodProbe.Result result = service.getBroadcastPeriodResult(
                android.os.SystemClock.elapsedRealtime());
        broadcastPeriodStatusView.setText(BroadcastPeriodProbe.displayText(result,
                service.getBroadcastPeriodTargetFingerprint(),
                android.os.SystemClock.elapsedRealtime(),
                BroadcastPeriodProbe.DEFAULT_DURATION_MS));
        boolean active = service.isBroadcastPeriodProbeActive();
        broadcastPeriodButton.setText(active ? "提前结束广播周期测试" : "测试本车广播周期 20 秒");
        broadcastPeriodButton.setEnabled(true);
    }

    /** 仅在用户点击时向已绑定服务发起一次测试，并立即展示实际交付结果。 */
    private void requestManualControl(PassiveKeyLogic.Action action) {
        String message = service == null ? "服务尚未绑定，请稍后重试" : service.requestManualControl(action);
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        refreshUi();
    }

    /** 直接打开本应用的通知使用权详情页，用户关闭再开启即可让系统重新绑定监听。 */
    private void openNotificationListenerSettings() {
        Intent detail = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS);
        detail.putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                new ComponentName(this, KeyNotificationBridgeService.class).flattenToString());
        try {
            startActivity(detail);
            Toast.makeText(this, "请关闭再开启本应用的通知使用权，然后返回", Toast.LENGTH_LONG).show();
        } catch (Throwable unavailable) {
            try {
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                Toast.makeText(this, "请在通知使用权列表中关闭再开启本应用", Toast.LENGTH_LONG).show();
            } catch (Throwable ignored) {
                Toast.makeText(this, "无法打开系统通知使用权设置", Toast.LENGTH_LONG).show();
            }
        }
    }

    /** 区分系统是否授权与监听实例是否真正在线，避免把“已授权”误显示为可用。 */
    private String notificationStatusText(boolean accessGranted, boolean connected) {
        if (!accessGranted) return "未授权";
        if (connected) return "已授权 · 监听在线";
        long downMs = KeyNotificationBridgeService.getListenerDownDurationMs();
        return downMs < PermissionAudit.LISTENER_REBIND_GRACE_MS
                ? "已授权 · 正在重连" : "已授权 · 监听未绑定";
    }

    private boolean logOperationBusy() {
        return LOG_EXPORT_BUSY.get() || LOG_UPLOAD_BUSY.get();
    }

    /** 上传是显式用户操作：普通排查和车型兼容上报都必须填写异常现象。 */
    private void promptLogUpload(boolean compatibilityReport) {
        if (logOperationBusy()) {
            Toast.makeText(this, "日志导出或上传正在进行，请稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(20);
        content.setPadding(padding, dp(4), padding, 0);
        TextView description = text(
                compatibilityReport
                        ? "用于上报未识别的车型或蓝牙钥匙格式。提交后会先临时扫描所有 BLE 设备约10秒，并把原始广播、地址、名称、Manufacturer Data、Service UUID/Data、当前可见 GATT 与诊断日志一起上传；不会自动上传。请写明车型、手机型号和看到的现象。"
                        : "将生成当前完整诊断ZIP并上传到 geelylog 服务。日志包、每一行日志和上传元数据都固定包含App版本与构建号，并包含固定日志UID；不包含账号、VIN、蓝牙MAC或钥匙密钥。服务端默认保留90天。异常现象为必填项。",
                13, COLOR_MUTED, Typeface.NORMAL);
        content.addView(description);
        EditText note = new EditText(this);
        note.setHint(compatibilityReport
                ? "必填，例如：吉利星愿，手机扫描不到 Geely_Auto 蓝牙钥匙，银河也无法连接"
                : "必填，例如：靠近未解锁，打开银河后约20秒才连接");
        note.setTextSize(14);
        note.setMinLines(3);
        note.setMaxLines(6);
        note.setGravity(Gravity.TOP | Gravity.START);
        note.setSingleLine(false);
        note.setTextColor(COLOR_TEXT);
        note.setHintTextColor(COLOR_MUTED);
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        noteLp.topMargin = dp(14);
        content.addView(note, noteLp);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("上传排查日志")
                .setView(content)
                .setNegativeButton("取消", null)
                .setPositiveButton("上传", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(view -> {
                    String noteText = LogUploadPolicy.sanitizeNote(note.getText().toString());
                    if (!LogUploadPolicy.validIssueDescription(noteText)) {
                        note.setError("请填写至少" + LogUploadPolicy.MIN_NOTE_CHARS + "个字符的异常现象");
                        return;
                    }
                    dialog.dismiss();
                    startLogUpload(noteText, compatibilityReport);
                }));
        dialog.show();
    }

    /** 兼容上报先抓取原始 BLE，再生成ZIP；普通排查仍只上传现有脱敏日志。 */
    private void startLogUpload(String note, boolean compatibilityReport) {
        if (logOperationBusy() || !LOG_UPLOAD_BUSY.compareAndSet(false, true)) {
            Toast.makeText(this, "日志导出或上传正在进行，请稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        PassiveKeyService uploadService = service;
        String initialSnapshot = buildUploadSnapshot(uploadService);
        Future<CompatibilityCapture.Result> captureFuture = compatibilityReport && uploadService != null
                ? uploadService.captureCompatibilityRaw(CompatibilityCapture.DEFAULT_DURATION_MS)
                : null;
        String reportNote = compatibilityReport ? "【车型兼容】" + note : note;
        Context appContext = getApplicationContext();
        uploadLogButton.setText(compatibilityReport ? "正在上报车型兼容日志…" : "正在生成并上传日志…");
        uploadLogStatusView.setText(compatibilityReport
                ? "车型兼容上报：正在扫描所有 BLE 设备约10秒，随后上传原始广播与诊断日志"
                : "日志上传：正在生成脱敏ZIP并上传，请保持网络连接");
        DiagnosticLog.event("Upload", "UPLOAD_REQUEST", "type="
                + (compatibilityReport ? "compatibility" : "diagnostic")
                + " app_version=" + DiagnosticLog.appVersion()
                + " note_chars=" + note.length());
        refreshUi();
        LOG_UPLOAD_EXECUTOR.execute(() -> {
            File temporary = null;
            LogUploadClient.Result result;
            try {
                Map<String, String> extraTexts = new LinkedHashMap<>();
                String snapshot = initialSnapshot;
                if (compatibilityReport) {
                    CompatibilityCapture.Result capture = captureFuture != null
                            ? waitForCompatibilityCapture(captureFuture, appContext)
                            : CompatibilityCapture.captureStandalone(appContext,
                            CompatibilityCapture.DEFAULT_DURATION_MS);
                    extraTexts.put("compatibility_capture.txt", capture.text);
                    DiagnosticLog.event("Compatibility", "CAPTURE_ATTACHED", capture.diagnosticSummary());
                    snapshot = buildUploadSnapshot(uploadService);
                }
                temporary = File.createTempFile("passive-key-upload-" + AppBuildInfo.fileTag(appContext) + "-",
                        ".zip", appContext.getCacheDir());
                Future<File> archive = DiagnosticLog.export(temporary, snapshot, extraTexts);
                File ready = archive.get();
                result = LogUploadClient.upload(appContext, ready, reportNote);
            } catch (Exception error) {
                DiagnosticLog.bridgeError("Upload", "UPLOAD_ARCHIVE_FAILED", error);
                result = new LogUploadClient.Result(false, "",
                        "生成日志包失败，请先清理旧日志后重试", 0);
            } finally {
                if (temporary != null && temporary.exists() && !temporary.delete()) {
                    DiagnosticLog.detail("Upload", "CACHE_CLEANUP_FAILED", "temporary_archive=true");
                }
                LOG_UPLOAD_BUSY.set(false);
            }
            LogUploadClient.Result finalResult = result;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (uploadLogButton != null) uploadLogButton.setText("上传排查日志给开发者");
                refreshUploadStatus();
                refreshUi();
                if (finalResult.ok) {
                    showUploadSuccess(finalResult.logId, finalResult.message);
                } else {
                    String firstLine = finalResult.message == null ? "上传失败" : finalResult.message.split("\n", 2)[0];
                    Toast.makeText(appContext, firstLine, Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private String buildUploadSnapshot(PassiveKeyService currentService) {
        return "snapshot_captured_mono_ms=" + android.os.SystemClock.elapsedRealtime()
                + "\nupload_requested_wall_ms=" + System.currentTimeMillis()
                + "\n" + (currentService == null ? "service_snapshot=unavailable"
                : currentService.getDiagnosticSnapshot());
    }

    /** 等待服务抓取完成；超时仍返回可诊断的失败附件，不让整个上传卡死。 */
    private CompatibilityCapture.Result waitForCompatibilityCapture(
            Future<CompatibilityCapture.Result> captureFuture, Context appContext) {
        try {
            return captureFuture.get(CompatibilityCapture.DEFAULT_DURATION_MS + 8_000L,
                    TimeUnit.MILLISECONDS);
        } catch (Exception error) {
            DiagnosticLog.event("Compatibility", "CAPTURE_WAIT_FAILED",
                    DiagnosticText.errorSummary(error));
            return CompatibilityCapture.unavailable("capture_wait_timeout");
        }
    }

    /** 上传成功后显示可复制编号，后续排查只凭编号即可定位D1日志包。 */
    private void showUploadSuccess(String logId, String message) {
        new AlertDialog.Builder(this)
                .setTitle("日志已上传")
                .setMessage(message + "\n\n排查时提供上面的编号即可。")
                .setNegativeButton("关闭", null)
                .setPositiveButton("复制编号", (dialog, which) -> copyToClipboard(logId))
                .show();
    }

    private void copyToClipboard(String value) {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("日志排查编号", value));
            Toast.makeText(this, "日志编号已复制", Toast.LENGTH_SHORT).show();
        }
    }

    private void refreshUploadStatus() {
        if (uploadLogStatusView == null) return;
        String id = LogUploadClient.lastLogId(this);
        long at = LogUploadClient.lastUploadAt(this);
        if (!id.isEmpty() && at > 0L) {
            String time = new SimpleDateFormat("MM-dd HH:mm", Locale.ROOT).format(new Date(at));
            uploadLogStatusView.setText("上次上传成功 · " + time + " · 编号 " + id);
            return;
        }
        String last = LogUploadClient.lastStatus(this);
        uploadLogStatusView.setText(last == null || last.isEmpty()
                ? "日志上传：仅点击后上传，服务端保留90天"
                : last);
    }

    /** 展示最多100个自动动作快照的当前数量与占用，不读取ZIP正文。 */
    private void refreshActionSnapshotUi() {
        if (actionSnapshotStatusView == null) return;
        if (service == null) {
            actionSnapshotStatusView.setText("自动动作快照：等待服务绑定");
            if (exportActionSnapshotsButton != null) exportActionSnapshotsButton.setEnabled(false);
            return;
        }
        String health = service.getActionSnapshotHealth();
        actionSnapshotStatusView.setText("自动动作快照：" + formatActionSnapshotHealth(health));
        if (exportActionSnapshotsButton != null) {
            exportActionSnapshotsButton.setEnabled(!logOperationBusy());
        }
    }

    /** 将内部健康字段转成用户可读的数量和约占用大小。 */
    private static String formatActionSnapshotHealth(String health) {
        String count = "0/100";
        long bytes = 0L;
        for (String field : health == null ? new String[0] : health.split("\\s+")) {
            if (field.startsWith("action_snapshots=")) {
                count = field.substring("action_snapshots=".length());
            } else if (field.startsWith("action_snapshot_bytes=")) {
                try {
                    bytes = Long.parseLong(field.substring("action_snapshot_bytes=".length()));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        String size = bytes >= 1024L * 1024L
                ? String.format(Locale.ROOT, "%.1f MiB", bytes / (1024.0 * 1024.0))
                : String.format(Locale.ROOT, "%.0f KiB", bytes / 1024.0);
        return count.replace("/", " / 最多 ") + " 个 · " + size;
    }

    /** 选择动作快照合集导出目标；每个内层ZIP对应一次解锁或上锁。 */
    private void chooseActionSnapshotExportDestination() {
        if (logOperationBusy()) return;
        actionSnapshotExportSnapshot = "snapshot_captured_mono_ms="
                + android.os.SystemClock.elapsedRealtime() + "\n"
                + (service == null ? "service_snapshot=unavailable" : service.getDiagnosticSnapshot());
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_LOCAL_ONLY, true);
        intent.putExtra(Intent.EXTRA_TITLE, "GeelyPassiveKey-action-snapshots-"
                + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date()) + ".zip");
        try {
            startActivityForResult(intent, REQUEST_ACTION_SNAPSHOT_EXPORT);
        } catch (RuntimeException unavailable) {
            DiagnosticLog.bridgeError("Export", "ACTION_SNAPSHOT_FILE_PICKER_ERROR", unavailable);
            Toast.makeText(this, "无法打开系统文件保存器", Toast.LENGTH_LONG).show();
        }
    }

    /** 把动作快照合集写入用户选择位置，不删除或修改原有100个快照。 */
    private void exportActionSnapshots(Uri destination, String snapshot) {
        if (!LOG_EXPORT_BUSY.compareAndSet(false, true)) return;
        Context appContext = getApplicationContext();
        LOG_EXPORT_EXECUTOR.execute(() -> {
            File temporary = null;
            String message;
            try {
                temporary = File.createTempFile("passive-key-actions-", ".zip", appContext.getCacheDir());
                File ready = DiagnosticLog.exportActionSnapshots(temporary, snapshot).get();
                try (FileInputStream input = new FileInputStream(ready);
                     OutputStream output = appContext.getContentResolver().openOutputStream(destination, "wt")) {
                    if (output == null) throw new java.io.IOException("输出文件不可用");
                    byte[] buffer = new byte[16384];
                    int count;
                    while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                }
                DiagnosticLog.event("Export", "ACTION_SNAPSHOTS_SAVED", "archive_bytes=" + ready.length());
                message = "动作快照合集已保存";
            } catch (Exception error) {
                DiagnosticLog.bridgeError("Export", "ACTION_SNAPSHOTS_EXPORT_FAILED", error);
                message = "动作快照导出失败，请重试";
            } finally {
                if (temporary != null && temporary.exists() && !temporary.delete()) {
                    DiagnosticLog.detail("Export", "CACHE_CLEANUP_FAILED", "temporary_archive=true");
                }
                LOG_EXPORT_BUSY.set(false);
            }
            String finalMessage = message;
            new Handler(Looper.getMainLooper()).post(() ->
                    Toast.makeText(appContext, finalMessage, Toast.LENGTH_LONG).show());
        });
        refreshUi();
    }

    /** 用户点击后通过系统文件选择器选择本地保存位置，无需存储权限，也不自动发送给他人。 */
    private void chooseLogExportDestination() {
        if (logOperationBusy()) return;
        exportSnapshot = "snapshot_captured_mono_ms=" + android.os.SystemClock.elapsedRealtime() + "\n"
                + (service == null ? "service_snapshot=unavailable" : service.getDiagnosticSnapshot());
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_LOCAL_ONLY, true);
        intent.putExtra(Intent.EXTRA_TITLE, "GeelyPassiveKey-logs-"
                + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date()) + ".zip");
        try {
            startActivityForResult(intent, REQUEST_LOG_EXPORT);
        } catch (RuntimeException unavailable) {
            DiagnosticLog.bridgeError("Export", "FILE_PICKER_ERROR", unavailable);
            Toast.makeText(this, "无法打开系统文件保存器", Toast.LENGTH_LONG).show();
        }
    }

    /** 保留导出快照的采集时刻，切换文件选择器时不丢失状态上下文。 */
    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putString("diagnostic_snapshot", exportSnapshot);
        outState.putString("action_snapshot_export", actionSnapshotExportSnapshot);
        outState.putInt("active_tab", activeTab);
        super.onSaveInstanceState(outState);
    }

    /** 在后台生成白名单ZIP并写入用户指定文件，日志写入与车控线程保持分离。 */
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_WIDGET_BIND) {
            boolean bound = WidgetTokenBridge.onBindResult(this, resultCode, data);
            Toast.makeText(this, bound ? "官方小组件已绑定，请打开配置页选择车辆" : "未绑定官方小组件",
                    Toast.LENGTH_LONG).show();
            refreshUi();
            return;
        }
        if (requestCode == REQUEST_WIDGET_CONFIGURE) {
            WidgetTokenBridge.refreshNow();
            refreshUi();
            return;
        }
        if (requestCode != REQUEST_LOG_EXPORT && requestCode != REQUEST_ACTION_SNAPSHOT_EXPORT) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            DiagnosticLog.detail("Export", requestCode == REQUEST_ACTION_SNAPSHOT_EXPORT
                    ? "ACTION_SNAPSHOT_EXPORT_CANCELLED" : "EXPORT_CANCELLED", "");
            return;
        }
        if (requestCode == REQUEST_ACTION_SNAPSHOT_EXPORT) {
            String snapshot = service == null ? actionSnapshotExportSnapshot
                    : "snapshot_captured_mono_ms=" + android.os.SystemClock.elapsedRealtime()
                    + "\n" + service.getDiagnosticSnapshot();
            exportActionSnapshots(data.getData(), snapshot);
            return;
        }
        if (!LOG_EXPORT_BUSY.compareAndSet(false, true)) return;
        Context appContext = getApplicationContext();
        Uri destination = data.getData();
        String snapshot = service == null ? exportSnapshot
                : "snapshot_captured_mono_ms=" + android.os.SystemClock.elapsedRealtime() + "\n" + service.getDiagnosticSnapshot();
        LOG_EXPORT_EXECUTOR.execute(() -> {
            File temporary = null;
            String message;
            try {
                temporary = File.createTempFile("passive-key-diagnostics-", ".zip", appContext.getCacheDir());
                Future<File> archive = DiagnosticLog.export(temporary, snapshot);
                File ready = archive.get();
                try (FileInputStream input = new FileInputStream(ready);
                     OutputStream output = appContext.getContentResolver().openOutputStream(destination, "wt")) {
                    if (output == null) throw new java.io.IOException("输出文件不可用");
                    byte[] buffer = new byte[16384];
                    int count;
                    while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                }
                DiagnosticLog.event("Export", "EXPORT_SAVED", "archive_bytes=" + ready.length());
                message = "排查日志已保存，可将 ZIP 提供给排查人员";
            } catch (Exception error) {
                DiagnosticLog.bridgeError("Export", "EXPORT_FAILED", error);
                message = "日志导出失败，请重试（已有日志仍保留）";
            } finally {
                if (temporary != null && temporary.exists() && !temporary.delete()) {
                    DiagnosticLog.detail("Export", "CACHE_CLEANUP_FAILED", "temporary_archive=true");
                }
                LOG_EXPORT_BUSY.set(false);
            }
            String finalMessage = message;
            new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(appContext, finalMessage, Toast.LENGTH_LONG).show());
        });
        refreshUi();
    }

    private void startPassiveKeyService() {
        try {
            Intent intent = new Intent(this, PassiveKeyService.class);
            intent.setAction(PassiveKeyService.ACTION_START);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }
        } catch (Throwable ignored) {
        }
    }

    private void bindPassiveKeyService() {
        if (bound || binding) return;
        binding = true;
        try {
            bindService(
                    new Intent(this, PassiveKeyService.class),
                    connection,
                    Context.BIND_AUTO_CREATE
            );
        } catch (Throwable ignored) {
            binding = false;
        }
    }

    private boolean hasBluetoothPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        }
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** 清空数据后通过系统对话框重新申请蓝牙权限，不替用户静默授予。 */
    private void requestBluetoothPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(new String[]{
                        Manifest.permission.BLUETOOTH_SCAN,
                        Manifest.permission.BLUETOOTH_CONNECT
                }, REQUEST_BT_PERMISSIONS);
            } else {
                requestPermissions(new String[]{
                        Manifest.permission.BLUETOOTH_SCAN,
                        Manifest.permission.BLUETOOTH_CONNECT
                }, REQUEST_BT_PERMISSIONS);
            }
        } else {
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION
            }, REQUEST_BT_PERMISSIONS);
        }
    }

    /** 系统通知权限单独申请，不和蓝牙权限混在同一个弹窗里。 */
    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return;
        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                REQUEST_NOTIFICATION_PERMISSION);
    }

    /** Android 16 的 RANGING 是运行时敏感权限；旧系统没有该项。 */
    private boolean hasRangingPermission() {
        return Build.VERSION.SDK_INT < 36
                || checkSelfPermission(Manifest.permission.RANGING)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** 判断 Android 13+ 的运行时通知权限是否已授予；旧系统视为已具备。 */
    private boolean hasNotificationRuntimePermission() {
        return Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** 权限结果明确反馈；扫描权限恢复后启动扫描，通知使用权仍须单独开启。 */
    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_BT_PERMISSIONS) {
            startPassiveKeyService();
            Toast.makeText(this, hasBluetoothPermissions()
                    ? (KeyNotificationBridgeService.isNotificationListenerEnabled(this)
                    ? "蓝牙权限已恢复，可以重新学习本车" : "蓝牙权限已恢复，请再开启通知使用权")
                    : "蓝牙权限尚未授予，无法扫描和学习本车地址", Toast.LENGTH_LONG).show();
            refreshUi();
        } else if (requestCode == REQUEST_NOTIFICATION_PERMISSION) {
            Toast.makeText(this, hasNotificationRuntimePermission()
                    ? "系统通知权限已授予" : "系统通知权限未授予，可稍后在这里补授权",
                    Toast.LENGTH_LONG).show();
            refreshUi();
        } else if (requestCode == REQUEST_WIFI_SSID_PERMISSION) {
            boolean granted = WifiSsidReader.hasSsidPermission(this);
            boolean retry = granted && pendingWifiSsidRead;
            pendingWifiSsidRead = false;
            Toast.makeText(this, granted
                    ? "定位权限已授予，可以读取 Wi-Fi 名称（仍需开启系统定位）"
                    : "未授予定位权限，Wi-Fi 驻留省电不会生效", Toast.LENGTH_LONG).show();
            if (granted && service != null) {
                service.setWifiPauseEnabled(new VehicleIdentityStore(this).isWifiPauseEnabled());
            }
            refreshUi();
            if (retry) {
                // 授权弹窗关闭后再读，避免部分 ROM 在回调瞬间尚未更新权限状态。
                handler.postDelayed(this::addCurrentWifiToPauseList, 350L);
            }
        } else if (requestCode == REQUEST_WIFI_NEARBY_PERMISSION) {
            boolean granted = WifiNearbyScanner.hasScanPermission(this);
            boolean retry = granted && pendingWifiNearbyPermission;
            pendingWifiNearbyPermission = false;
            Toast.makeText(this, granted
                    ? "已授权，可检测周边 Wi-Fi（不必连接）"
                    : "未授权，附近 Wi-Fi 判定不会生效", Toast.LENGTH_LONG).show();
            if (granted && service != null) {
                service.setWifiNearbyEnabled(new VehicleIdentityStore(this).isWifiNearbyPauseEnabled());
            }
            refreshUi();
            if (retry) {
                handler.postDelayed(this::addCurrentNearbyWifi, 350L);
            }
        } else if (requestCode == REQUEST_RANGING_PERMISSION) {
            if (hasRangingPermission()) {
                toggleRanging();
            } else {
                Toast.makeText(this, "未授予测距权限，实时测距不可用",
                        Toast.LENGTH_LONG).show();
                if (rangingDetailView != null) {
                    rangingDetailView.setText("未授予 RANGING 权限，实时测距不可用");
                }
            }
        }
    }

    private boolean isBatteryWhitelisted() {
        try {
            PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
            return powerManager != null && powerManager.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void requestBatteryWhitelist() {
        if (isBatteryWhitelisted()) {
            if (OppoSystemSettings.isOppoFamily() && OppoSystemSettings.openBatterySettings(this)) {
                Toast.makeText(this, "白名单已就绪；请在 ColorOS 电池页再允许后台活动",
                        Toast.LENGTH_LONG).show();
                return;
            }
            Toast.makeText(this, "本应用已在电池白名单中，打开系统电池优化设置供你查看",
                    Toast.LENGTH_LONG).show();
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Throwable ignored) {
                Toast.makeText(this, "当前系统没有可打开的电池优化设置页", Toast.LENGTH_LONG).show();
            }
            return;
        }
        try {
            Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Throwable ignored) {
                Toast.makeText(this, "当前系统无法打开电池白名单页面，请在应用详情中手动设置",
                        Toast.LENGTH_LONG).show();
                openAppDetails();
            }
        }
    }

    /** 各 ROM 都没有公开的最近任务锁定 API，这里按厂商给出可直接照做的操作说明。 */
    private void showBackgroundLockGuide() {
        boolean oppo = OppoSystemSettings.isOppoFamily();
        String message;
        if (oppo) {
            message = "ColorOS 会在息屏或切到后台后挂起蓝牙扫描，前台服务也不能完全阻止。\n\n"
                    + OppoBackgroundPolicy.guideSteps() + "\n\n"
                    + "锁定后系统清理后台时更不容易杀掉本应用。";
        } else {
            message = "Android/OriginOS 没有允许普通 App 自动锁定最近任务卡片的公开接口。\n\n"
                    + "请按下面操作：\n"
                    + "1. 从屏幕底部上滑并停留，打开最近任务；\n"
                    + "2. 找到“吉利无感钥匙”卡片；\n"
                    + "3. 长按卡片，或点卡片右上角菜单，选择“锁定”；\n"
                    + "4. 再确认自启动和后台高耗电已允许。\n\n"
                    + "锁定后系统清理后台时更不容易杀掉本应用。";
        }
        new AlertDialog.Builder(this)
                .setTitle(oppo ? "ColorOS 后台保活" : "锁定应用后台")
                .setMessage(message)
                .setNegativeButton("关闭", null)
                .setPositiveButton("打开后台设置", (dialog, which) -> openBackgroundHighUsageSettings())
                .show();
    }

    /** ColorOS 优先直达厂商电池页，其他系统走通用电池优化页，最后回退应用详情。 */
    private void openBackgroundHighUsageSettings() {
        if (OppoSystemSettings.isOppoFamily() && OppoSystemSettings.openBatterySettings(this)) {
            Toast.makeText(this, "请在 ColorOS 电池页允许后台活动，并关闭智能省电限制",
                    Toast.LENGTH_LONG).show();
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            Toast.makeText(this, "请在系统页允许本应用后台高耗电", Toast.LENGTH_LONG).show();
        } catch (Throwable unavailable) {
            Toast.makeText(this, "系统未提供后台高耗电页，打开应用详情", Toast.LENGTH_LONG).show();
            openAppDetails();
        }
    }

    private void openAppDetails() {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Throwable ignored) {
        }
    }

    /** 尾号只设置扫描匹配提示，不宣称已识别车辆或获得MAC。 */
    private void promptBindByVinSuffix() {
        final EditText input = new EditText(this);
        input.setHint("例如 123（留空则走自动识别）");
        input.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("设置本车尾号匹配")
                .setMessage("尾号仅用来匹配本车蓝牙名称，不能推算蓝牙地址。地址仍须实际扫描或连接读取；银河已连且停止广播时，填尾号也不会直接得到地址。")
                .setView(input)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (dialog, which) -> {
                    String text = input.getText() != null ? input.getText().toString().trim() : "";
                    if (!text.isEmpty() && service != null) {
                        service.bindByVinSuffix(text);
                        refreshUi();
                    }
                })
                .show();
    }

    /**
     * 弹出自定义触发设置框：连接预热、靠近解锁、离开上锁阈值与离开确认秒数。
     * 独立弹窗固定展示字段含义、范围与推荐值；只在用户保存且四项校验通过后写配置。
     */
    private void promptCustomThresholds() {
        if (thresholdSettingsDialog != null && thresholdSettingsDialog.isShowing()) return;
        VehicleIdentityStore store = new VehicleIdentityStore(this);
        PassiveKeyService.Status status = service != null ? service.getStatus() : null;
        float unlockDbm = status != null ? status.unlockDbm : store.getUnlockDbm();
        float lockDbm = status != null ? status.lockDbm : store.getLockDbm();
        long dwellMs = status != null ? status.lockDwellMs : store.getLockDwellMs();
        float connectDbm = status != null ? status.connectDbm : store.getConnectDbm();
        thresholdSettingsDialog = ThresholdSettingsDialog.show(this, unlockDbm, lockDbm, dwellMs, connectDbm,
                (unlock, lock, dwell, connect) -> {
            if (service != null) {
                service.updateThresholds(unlock, lock, dwell, connect);
            } else {
                store.saveThresholds(unlock, lock, dwell, connect);
            }
            Toast.makeText(this, "自定义阈值已保存并立即生效", Toast.LENGTH_SHORT).show();
            refreshUi();
        });
    }

    /**
     * Wi-Fi 名称属于定位敏感信息：先确认权限与系统定位已开启，再读取。
     *
     * 缺少 ACCESS_WIFI_STATE 是 Manifest 问题，只能提示安装修复版本；定位权限申请后
     * 自动重试读取，避免用户必须自己再点一次按钮。
     */
    private boolean ensureWifiSsidReady() {
        if (!WifiSsidReader.hasWifiStatePermission(this)) {
            Toast.makeText(this,
                    "缺少 Wi-Fi 状态权限（ACCESS_WIFI_STATE），该版本无法读取名称；请更新到修复版本",
                    Toast.LENGTH_LONG).show();
            return false;
        }
        if (!WifiSsidReader.hasSsidPermission(this)) {
            pendingWifiSsidRead = true;
            Toast.makeText(this, "请授予定位权限，才能读取当前 Wi-Fi 名称", Toast.LENGTH_LONG).show();
            requestWifiSsidPermission();
            return false;
        }
        if (!WifiSsidReader.isLocationEnabled(this)) {
            Toast.makeText(this, "系统定位已关闭，系统会隐藏 Wi-Fi 名称；请先打开定位再重试",
                    Toast.LENGTH_LONG).show();
            return false;
        }
        return true;
    }

    /** 按读取结果给出可执行的原因，而不是一律提示“读不到”。 */
    private void handleWifiSsidFailure(WifiSsidReader.Result result) {
        if (result == null) {
            Toast.makeText(this, WifiSsidStatus.ERROR.message(), Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, result.status.message(), Toast.LENGTH_LONG).show();
        if (result.status.needsLocationPermission()) {
            pendingWifiSsidRead = true;
            requestWifiSsidPermission();
        } else if (result.status.needsLocationEnabled()) {
            try {
                startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
            } catch (Throwable ignored) {
                // 部分 ROM 没有该入口时至少保留上面的 Toast 说明。
            }
        }
    }

    private void requestWifiSsidPermission() {
        if (WifiSsidReader.hasSsidPermission(this)) return;
        requestPermissions(new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
        }, REQUEST_WIFI_SSID_PERMISSION);
    }

    /** 把当前已连接的 Wi-Fi 加入名单（已存在则不重复添加）。 */
    private void addCurrentWifiToPauseList() {
        if (!ensureWifiSsidReady()) return;
        WifiSsidReader.Result result = WifiSsidReader.read(this);
        if (!result.ok()) {
            handleWifiSsidFailure(result);
            return;
        }
        String current = result.ssid;
        VehicleIdentityStore store = new VehicleIdentityStore(this);
        List<String> list = store.getWifiPauseSsids();
        if (list.contains(current)) {
            Toast.makeText(this, "名单中已有：" + current, Toast.LENGTH_SHORT).show();
            return;
        }
        list.add(current);
        store.setWifiPauseSsids(list);
        if (service != null) service.setWifiPauseSsids(list);
        Toast.makeText(this, "已加入 Wi-Fi 名单：" + current, Toast.LENGTH_SHORT).show();
        refreshUi();
    }

    /** 多选管理 Wi-Fi 名单：勾选保留，取消勾选即移除；也可手动输入或记录当前网络。 */
    private void showWifiPauseListDialog() {
        VehicleIdentityStore store = new VehicleIdentityStore(this);
        List<String> configured = store.getWifiPauseSsids();
        String current = WifiSsidReader.hasWifiStatePermission(this)
                && WifiSsidReader.hasSsidPermission(this)
                ? WifiSsidReader.readCurrent(this) : "";

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(6), dp(20), dp(2));
        content.addView(text("勾选需要暂停蓝牙扫描的 Wi-Fi，可多选；取消勾选保存后即从名单移除。",
                12, COLOR_MUTED, Typeface.NORMAL));

        LinearLayout listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(listContainer);
        Map<String, CheckBox> boxes = new LinkedHashMap<>();
        for (String ssid : configured) addWifiCheckBox(listContainer, boxes, ssid, true);
        if (!current.isEmpty() && !boxes.containsKey(current)) {
            // 当前网络只作为可选项展示，不默认勾选，避免仅查看名单时被静默加入。
            addWifiCheckBox(listContainer, boxes, current, false);
        }
        if (boxes.isEmpty()) {
            listContainer.addView(text("当前名单为空。可连接目标 Wi-Fi 后点“记录当前”，或在下方手动输入。",
                    12, COLOR_MUTED, Typeface.NORMAL));
        }

        EditText input = new EditText(this);
        input.setHint("手动输入 Wi-Fi 名称（区分大小写）");
        input.setSingleLine(true);
        input.setTextColor(COLOR_TEXT);
        input.setHintTextColor(COLOR_MUTED);
        Button addButton = outlinedButton("添加");
        LinearLayout addRow = new LinearLayout(this);
        addRow.setOrientation(LinearLayout.HORIZONTAL);
        addRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams addInputLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams addBtnLp = new LinearLayout.LayoutParams(dp(88), dp(46));
        addBtnLp.leftMargin = dp(8);
        addRow.addView(input, addInputLp);
        addRow.addView(addButton, addBtnLp);
        LinearLayout.LayoutParams addRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        addRowLp.topMargin = dp(10);
        content.addView(addRow, addRowLp);

        Button captureButton = tonalButton("记录当前已连接 Wi-Fi");
        captureButton.setOnClickListener(v -> {
            if (!ensureWifiSsidReady()) return;
            WifiSsidReader.Result result = WifiSsidReader.read(this);
            if (!result.ok()) {
                handleWifiSsidFailure(result);
                return;
            }
            String connected = result.ssid;
            if (boxes.containsKey(connected)) {
                boxes.get(connected).setChecked(true);
                Toast.makeText(this, "名单中已有：" + connected, Toast.LENGTH_SHORT).show();
                return;
            }
            addWifiCheckBox(listContainer, boxes, connected, true);
        });
        LinearLayout.LayoutParams captureLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46));
        captureLp.topMargin = dp(10);
        content.addView(captureButton, captureLp);

        addButton.setOnClickListener(v -> {
            String normalized = WifiPausePolicy.normalizeSsid(
                    input.getText() == null ? "" : input.getText().toString());
            if (normalized.isEmpty()) {
                Toast.makeText(this, "请输入有效的 Wi-Fi 名称", Toast.LENGTH_SHORT).show();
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

        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);

        new AlertDialog.Builder(this)
                .setTitle("Wi-Fi 省电名单（可多选）")
                .setView(scroll)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存名单", (dialog, which) -> {
                    List<String> selected = new ArrayList<>();
                    for (Map.Entry<String, CheckBox> entry : boxes.entrySet()) {
                        if (entry.getValue().isChecked()) selected.add(entry.getKey());
                    }
                    VehicleIdentityStore latest = new VehicleIdentityStore(this);
                    latest.setWifiPauseSsids(selected);
                    if (service != null) service.setWifiPauseSsids(selected);
                    Toast.makeText(this, selected.isEmpty()
                            ? "名单已清空，不会因 Wi-Fi 暂停扫描"
                            : "已保存 " + selected.size() + " 个 Wi-Fi", Toast.LENGTH_SHORT).show();
                    refreshUi();
                })
                .show();
    }

    private void addWifiCheckBox(LinearLayout container, Map<String, CheckBox> boxes,
                                 String ssid, boolean checked) {
        CheckBox box = new CheckBox(this);
        box.setText(ssid);
        box.setTextColor(COLOR_TEXT);
        box.setTextSize(14);
        box.setChecked(checked);
        box.setPadding(dp(4), dp(6), dp(4), dp(6));
        boxes.put(ssid, box);
        container.addView(box);
    }

    /** 刷新 Wi-Fi 省电卡片与开关；服务未绑定时回退读取本地配置。 */
    /** 用真实扫描开关状态描述当前是否在扫蓝牙，避免用户只能靠通知文案猜。 */
    private String scanStateText(PassiveKeyService.Status status) {
        if (status == null) return "服务未绑定，无法确认";
        if (!status.serviceEnabled) return "已停止（服务总开关关闭）";
        if (!status.bluetoothOn) return "无法扫描（系统蓝牙已关闭）";
        if (status.scanning) {
            return status.wifiPaused ? "低频扫描中（Wi-Fi 驻留）" : "正在扫描";
        }
        if (status.wifiPaused) return "正在恢复低频扫描";
        return "未在扫描，正在自动恢复";
    }

    /** 通知/首页共用：区分“仍在指定 Wi-Fi”“已断开/已消失但保留宽限”“附近通道”。 */
    private static String wifiPauseStatusShort(PassiveKeyService.Status status) {
        if (status == null) return "已暂停连续扫描";
        switch (status.wifiPauseStatus) {
            case "CONNECTED_DISCONNECTED":
                return "Wi-Fi 已断开，即将恢复全速扫描";
            case "CONNECTED_UNREADABLE":
                return "Wi-Fi 名称暂不可读，保持低频扫描";
            case "NEARBY_LOST":
                return "附近 Wi-Fi 已消失，即将恢复全速扫描";
            case "NEARBY_UNREADABLE":
                return "附近 Wi-Fi 状态暂不可读，保持低频扫描";
            case "NEARBY":
                return "附近命中，低频扫描中，靠近自动全速";
            case "CONNECTED":
                return "低频扫描中，靠近自动全速";
            default:
                return "低频扫描中";
        }
    }

    private static String wifiPauseStatusLine(PassiveKeyService.Status status) {
        if (status == null) return "未知";
        if (!status.wifiPauseEnabled && !status.wifiNearbyEnabled) return "关闭";
        if (!status.wifiPaused) {
            return status.wifiNearbyEnabled && status.wifiNearbyHit ? "附近已命中，确认中" : "监听中";
        }
        switch (status.wifiPauseStatus) {
            case "CONNECTED_DISCONNECTED":
                return "Wi-Fi 已断开 · 即将恢复全速";
            case "CONNECTED_UNREADABLE":
                return "Wi-Fi 名称暂不可读 · 低频扫描";
            case "NEARBY_LOST":
                return "附近 Wi-Fi 已消失 · 即将恢复全速";
            case "NEARBY_UNREADABLE":
                return "附近 Wi-Fi 状态暂不可读 · 低频扫描";
            case "NEARBY":
                return "附近命中 · 低频扫描";
            default:
                return "低频扫描中";
        }
    }

    private void refreshWifiPauseUi(PassiveKeyService.Status status) {
        if (wifiPauseSwitch == null || wifiPauseStatusView == null) return;
        VehicleIdentityStore store = new VehicleIdentityStore(this);
        boolean enabled = status != null ? status.wifiPauseEnabled : store.isWifiPauseEnabled();
        int count = status != null ? status.wifiPauseSsidCount : store.getWifiPauseSsids().size();
        String current = status != null ? status.currentWifiSsid : "";
        boolean paused = status != null && status.wifiPaused;
        boolean hasPermission = WifiSsidReader.hasSsidPermission(this);
        boolean hasWifiState = WifiSsidReader.hasWifiStatePermission(this);

        String currentDisplay = current;
        if (currentDisplay.isEmpty()) {
            if (!hasWifiState) {
                currentDisplay = "缺少 Wi-Fi 状态权限（需更新修复版）";
            } else if (!enabled) {
                currentDisplay = "未启用（开启后读取）";
            } else if (!hasPermission) {
                currentDisplay = "未授权定位，读不到名称";
            } else if (!WifiSsidReader.isLocationEnabled(this)) {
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
            detail.append(" · ").append(wifiPauseStatusShort(status));
        } else {
            detail.append(" · 监听中；命中名单且车辆安静后暂停");
        }
        // 直接回答“到底在不在扫描”：把真实的扫描开关状态写出来，不再让用户从通知文案推断。
        detail.append("\n蓝牙扫描：").append(scanStateText(status));
        if (!hasWifiState) {
            detail.append("\n当前版本未声明 ACCESS_WIFI_STATE，系统不允许读取 Wi-Fi 状态；请更新到修复版。");
        } else if (!hasPermission) {
            detail.append("\n需要定位权限；点“记录当前 Wi-Fi”会先申请。系统定位关闭时同样读不到名称。");
        } else if (!WifiSsidReader.isLocationEnabled(this)) {
            detail.append("\n系统定位已关闭，请打开后再记录 Wi-Fi。");
        }
        wifiPauseStatusView.setText(detail.toString());
        wifiPauseAddButton.setEnabled(hasWifiState);
        wifiPauseManageButton.setEnabled(hasWifiState);
    }

    /**
     * 附近判定前置检查：权限、系统定位与 Wi-Fi 开关。
     *
     * 与「读取 SSID」不同，Android 13+ 只需 NEARBY_WIFI_DEVICES，且不再要求系统定位；
     * 低版本仍必须精确定位权限 + 定位开启，否则系统直接返回空列表。
     */
    private boolean ensureWifiNearbyReady() {
        if (!WifiNearbyScanner.hasScanPermission(this)) {
            pendingWifiNearbyPermission = true;
            Toast.makeText(this, "请授予“附近的 Wi-Fi 设备”权限，才能检测周边指定 Wi-Fi",
                    Toast.LENGTH_LONG).show();
            String[] missing = WifiNearbyScanner.missingPermissions(this);
            if (missing.length > 0) {
                requestPermissions(missing, REQUEST_WIFI_NEARBY_PERMISSION);
            }
            return false;
        }
        if (WifiNearbyScanner.needsLocationEnabled(this)
                && !WifiSsidReader.isLocationEnabled(this)) {
            Toast.makeText(this, "系统定位已关闭，系统不会提供周边 Wi-Fi 列表；请先打开定位",
                    Toast.LENGTH_LONG).show();
            openLocationSettingsQuietly();
            return false;
        }
        return true;
    }

    /** 部分 ROM 没有定位设置入口，打开失败时保留上面的 Toast 说明即可。 */
    private void openLocationSettingsQuietly() {
        try {
            startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
        } catch (Throwable ignored) {
        }
    }

    /** 把当前已连接网络加入「附近」名单；连接只是最方便的取样方式，名单本身不要求连接。 */
    private void addCurrentNearbyWifi() {
        if (!ensureWifiNearbyReady()) return;
        WifiSsidReader.Result result = WifiSsidReader.read(this);
        if (!result.ok()) {
            handleWifiSsidFailure(result);
            return;
        }
        String current = result.ssid;
        VehicleIdentityStore store = new VehicleIdentityStore(this);
        List<String> list = store.getWifiNearbySsids();
        boolean added = !list.contains(current);
        if (added) {
            list.add(current);
            store.setWifiNearbySsids(list);
            if (service != null) service.setWifiNearbySsids(list);
        }
        // 同时记录当前 BSSID，减少楼上/隔壁同名 AP 的误判机会。
        WifiNearbyScanner.Result scanned = WifiNearbyScanner.read(this);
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
                if (service != null) service.setWifiNearbyBssids(bssids);
            }
        }
        Toast.makeText(this, added
                ? ("已加入附近名单：" + current + (addedBssid > 0
                ? "（含 " + addedBssid + " 个 BSSID）" : ""))
                : ("附近名单中已有：" + current), Toast.LENGTH_SHORT).show();
        refreshUi();
    }

    /** 管理「附近存在」名单：多选 SSID，并可选择是否限定 BSSID。 */
    private void showWifiNearbyListDialog() {
        VehicleIdentityStore store = new VehicleIdentityStore(this);
        List<String> configured = store.getWifiNearbySsids();
        List<String> configuredBssids = store.getWifiNearbyBssids();
        WifiNearbyScanner.Result scanned = WifiNearbyScanner.hasScanPermission(this)
                ? WifiNearbyScanner.read(this) : null;
        List<WifiNearbyPresence.Observation> observations = scanned != null
                ? scanned.observations
                : java.util.Collections.<WifiNearbyPresence.Observation>emptyList();

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(6), dp(20), dp(2));
        content.addView(text("勾选后，周边出现这些 Wi-Fi 时即暂停蓝牙扫描，无需连接。"
                        + "取消勾选保存后从名单移除。",
                12, COLOR_MUTED, Typeface.NORMAL));

        LinearLayout listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(listContainer);
        Map<String, CheckBox> boxes = new LinkedHashMap<>();
        for (String ssid : configured) addWifiCheckBox(listContainer, boxes, ssid, true);
        // 周边实测到的网络作为候选，默认不勾选，避免仅查看时被静默加入。
        for (WifiNearbyPresence.Observation observation : observations) {
            if (observation.ssid.isEmpty() || boxes.containsKey(observation.ssid)) continue;
            addWifiCheckBox(listContainer, boxes, observation.ssid, false);
        }
        if (boxes.isEmpty()) {
            listContainer.addView(text("当前名单为空，周边也暂未扫描到 Wi-Fi。可在下方手动输入公司 Wi-Fi 名称。",
                    12, COLOR_MUTED, Typeface.NORMAL));
        }

        CheckBox strictBssid = new CheckBox(this);
        strictBssid.setText("只认已记录的 BSSID（更严格，避免隔壁同名网络）");
        strictBssid.setTextColor(COLOR_TEXT);
        strictBssid.setTextSize(13);
        strictBssid.setChecked(!configuredBssids.isEmpty());
        LinearLayout.LayoutParams strictLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        strictLp.topMargin = dp(12);
        content.addView(strictBssid, strictLp);
        content.addView(text("已记录 BSSID：" + configuredBssids.size() + " 个"
                        + (configuredBssids.isEmpty() ? "" : "\n" + String.join("\n", configuredBssids)),
                11, COLOR_MUTED, Typeface.NORMAL));

        EditText input = new EditText(this);
        input.setHint("手动输入 Wi-Fi 名称（区分大小写）");
        input.setSingleLine(true);
        input.setTextColor(COLOR_TEXT);
        input.setHintTextColor(COLOR_MUTED);
        Button addButton = outlinedButton("添加");
        LinearLayout addRow = new LinearLayout(this);
        addRow.setOrientation(LinearLayout.HORIZONTAL);
        addRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams addInputLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams addBtnLp = new LinearLayout.LayoutParams(dp(88), dp(46));
        addBtnLp.leftMargin = dp(8);
        addRow.addView(input, addInputLp);
        addRow.addView(addButton, addBtnLp);
        LinearLayout.LayoutParams addRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        addRowLp.topMargin = dp(10);
        content.addView(addRow, addRowLp);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("附近的 Wi-Fi 名单")
                .setView(content)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        addButton.setOnClickListener(v -> {
            String value = WifiPausePolicy.normalizeSsid(input.getText().toString());
            if (value.isEmpty()) {
                Toast.makeText(this, "请输入有效的 Wi-Fi 名称", Toast.LENGTH_SHORT).show();
                return;
            }
            if (boxes.containsKey(value)) {
                boxes.get(value).setChecked(true);
                Toast.makeText(this, "名单中已有：" + value, Toast.LENGTH_SHORT).show();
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
                    if (!strictBssid.isChecked()) {
                        // 关闭严格模式时清空白名单，回到纯 SSID 判定。
                        store.setWifiNearbyBssids(new ArrayList<>());
                        if (service != null) service.setWifiNearbyBssids(new ArrayList<>());
                    }
                    if (service != null) service.setWifiNearbySsids(selected);
                    Toast.makeText(this, "已保存附近名单：" + selected.size() + " 个网络",
                            Toast.LENGTH_SHORT).show();
                    dialog.dismiss();
                    refreshUi();
                }));
        dialog.show();
    }

    /** 刷新「附近存在」通道的状态行，并把真实扫描状态一并写出来。 */
    private void refreshWifiNearbyUi(PassiveKeyService.Status status) {
        if (wifiNearbySwitch == null || wifiNearbyStatusView == null) return;
        VehicleIdentityStore store = new VehicleIdentityStore(this);
        boolean enabled = status != null ? status.wifiNearbyEnabled : store.isWifiNearbyPauseEnabled();
        int ssidCount = status != null ? status.wifiNearbySsidCount : store.getWifiNearbySsids().size();
        int bssidCount = status != null ? status.wifiNearbyBssidCount : store.getWifiNearbyBssids().size();
        boolean hit = status != null && status.wifiNearbyHit;
        int rssi = status != null ? status.wifiNearbyRssi : -127;
        boolean byNearby = status != null && status.wifiPausedByNearby;
        boolean hasPermission = WifiNearbyScanner.hasScanPermission(this);
        boolean locationRequired = WifiNearbyScanner.needsLocationEnabled(this);
        boolean locationOn = WifiSsidReader.isLocationEnabled(this);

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
            detail.append("\n周边采样：").append(nearbyStatusLabel(nearbyStatusName));
        }
        detail.append("\n蓝牙扫描：").append(scanStateText(status));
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

    /** 采样状态名转成中文，避免界面直接暴露枚举。 */
    private static String nearbyStatusLabel(String name) {
        if (name == null || name.isEmpty()) return "尚未采样";
        switch (name) {
            case "OK": return "已读取周边列表";
            case "EMPTY": return "周边暂未扫到 Wi-Fi";
            case "NO_WIFI_SERVICE": return "系统无 Wi-Fi 服务";
            case "WIFI_DISABLED": return "系统 Wi-Fi 已关闭";
            case "NO_PERMISSION": return "缺少 Wi-Fi 权限";
            case "LOCATION_DISABLED": return "系统定位已关闭";
            case "SECURITY_EXCEPTION": return "系统拒绝读取";
            default: return "读取失败";
        }
    }

    /** 重学先检查两类权限，缺失时给出实际入口，避免清空后看起来毫无反应。 */
    private void confirmResetIdentity() {
        if (!hasBluetoothPermissions()) {
            Toast.makeText(this, "先授予蓝牙扫描/连接权限，再重新学习", Toast.LENGTH_LONG).show();
            requestBluetoothPermissions();
            return;
        }
        if (!KeyNotificationBridgeService.isNotificationListenerEnabled(this)) {
            new AlertDialog.Builder(this)
                    .setTitle("需要通知使用权")
                    .setMessage("开启本应用的通知使用权后，才能确认银河蓝牙钥匙的连接状态并学习本车。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("去开启", (dialog, which) ->
                            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)))
                    .show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("重新学习本车")
                .setMessage("清除现有车辆身份并重新扫描。若银河已连接，会先尝试读取当前真实连接；系统未提供地址时，请保持本应用运行，在银河先断开蓝牙钥匙再连接。")
                .setNegativeButton("取消", null)
                .setPositiveButton("开始学习", (dialog, which) -> {
                    if (service != null) {
                        service.resetLearnedVehicle();
                    } else {
                        new VehicleIdentityStore(this).clear();
                        startPassiveKeyService();
                    }
                    Toast.makeText(this, service == null ? "已清除旧身份，正在等待服务扫描"
                            : service.getStatus().learningMessage, Toast.LENGTH_LONG).show();
                    refreshUi();
                })
                .show();
    }

    private TextView text(String value, int sp, int color, int style) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        view.setTypeface(Typeface.DEFAULT, style);
        return view;
    }

    private LinearLayout.LayoutParams supportLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.topMargin = dp(9);
        return lp;
    }

    private LinearLayout card() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(18), dp(18), dp(18), dp(18));
        layout.setBackground(roundedBackground(COLOR_CARD, 20));
        return layout;
    }

    private LinearLayout heroCard() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(20), dp(20), dp(20), dp(14));
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(15, 39, 50), COLOR_CARD}
        );
        bg.setCornerRadius(dp(24));
        bg.setStroke(dp(1), Color.rgb(35, 67, 82));
        layout.setBackground(bg);
        return layout;
    }

    private LinearLayout clickableCard() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(18), dp(18), dp(18), dp(18));
        layout.setClickable(true);
        layout.setFocusable(true);
        layout.setBackground(rippleBackground(COLOR_CARD, COLOR_OUTLINE, 20,
                Color.argb(34, 255, 255, 255)));
        return layout;
    }

    private GradientDrawable roundedBackground(int color, int radiusDp) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(radiusDp));
        return background;
    }

    private RippleDrawable rippleBackground(int fillColor, int strokeColor, int radiusDp,
                                            int rippleColor) {
        GradientDrawable content = roundedBackground(fillColor, radiusDp);
        if (strokeColor != Color.TRANSPARENT) content.setStroke(dp(1), strokeColor);
        GradientDrawable mask = roundedBackground(Color.WHITE, radiusDp);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    private void addDivider(LinearLayout parent) {
        View divider = new View(this);
        divider.setBackgroundColor(COLOR_OUTLINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        lp.topMargin = dp(2);
        lp.bottomMargin = dp(2);
        parent.addView(divider, lp);
    }

    private Switch switchToggle() {
        Switch toggle = new Switch(this);
        toggle.setText("");
        toggle.setShowText(false);
        toggle.setMinWidth(dp(48));
        toggle.setMinimumWidth(dp(48));
        int[][] states = new int[][]{
                new int[]{android.R.attr.state_checked},
                new int[]{}
        };
        toggle.setTrackTintList(new ColorStateList(states,
                new int[]{COLOR_PRIMARY_CONTAINER, COLOR_OUTLINE}));
        toggle.setThumbTintList(new ColorStateList(states,
                new int[]{COLOR_PRIMARY, COLOR_MUTED}));
        return toggle;
    }

    private void addSwitchRow(LinearLayout parent, String title, String detail,
                              Switch toggle, boolean last) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(66));
        row.setPadding(dp(4), dp(10), dp(4), dp(10));
        row.setClickable(true);
        row.setFocusable(true);
        row.setBackground(rippleBackground(Color.TRANSPARENT, Color.TRANSPARENT,
                12, Color.argb(28, 255, 255, 255)));

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = text(title, 15, COLOR_TEXT, Typeface.BOLD);
        TextView detailView = text(detail, 12, COLOR_MUTED, Typeface.NORMAL);
        detailView.setLineSpacing(dp(1), 1.05f);
        copy.addView(titleView);
        LinearLayout.LayoutParams detailLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        detailLp.topMargin = dp(3);
        copy.addView(detailView, detailLp);
        row.addView(copy, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams toggleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        toggleLp.leftMargin = dp(12);
        row.addView(toggle, toggleLp);
        toggle.setContentDescription(title + "，" + detail);
        row.setOnClickListener(v -> {
            if (toggle.isEnabled()) toggle.setChecked(!toggle.isChecked());
        });
        parent.addView(row);
        if (!last) addDivider(parent);
    }

    private Button filledButton(String label) {
        return styledButton(label, COLOR_PRIMARY, COLOR_ON_PRIMARY,
                Color.TRANSPARENT, Color.argb(50, 0, 0, 0));
    }

    private Button tonalButton(String label) {
        return styledButton(label, COLOR_PRIMARY_CONTAINER, COLOR_ON_PRIMARY_CONTAINER,
                Color.TRANSPARENT, Color.argb(38, 255, 255, 255));
    }

    private Button outlinedButton(String label) {
        return styledButton(label, Color.TRANSPARENT, COLOR_PRIMARY,
                COLOR_OUTLINE, Color.argb(32, 255, 255, 255));
    }

    private Button dangerOutlinedButton(String label) {
        return styledButton(label, Color.TRANSPARENT, COLOR_RED,
                COLOR_RED, Color.argb(32, 255, 154, 168));
    }

    private Button styledButton(String label, int fillColor, int textColor,
                                int strokeColor, int rippleColor) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(textColor);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(50));
        button.setMinimumHeight(dp(50));
        button.setPadding(dp(16), 0, dp(16), 0);
        button.setStateListAnimator(null);
        button.setBackground(rippleBackground(fillColor, strokeColor, 16, rippleColor));
        return button;
    }

    private LinearLayout.LayoutParams cardLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = dp(4);
        return lp;
    }

    private LinearLayout.LayoutParams buttonLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(50)
        );
        lp.topMargin = dp(12);
        return lp;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private String yesNo(boolean value) {
        return value ? "已开启" : "未开启";
    }

}
